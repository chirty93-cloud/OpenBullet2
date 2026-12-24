"""Offline desktop upgrade and recovery. Both local releases must be signed."""
import argparse
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile

from desktop_runtime import NAME, WINDOWS, TYPE, installed, versions


def number(version):
    if not re.fullmatch(r"(?:0|[1-9][0-9]{0,4})(?:\.(?:0|[1-9][0-9]{0,4})){2}", version):
        raise ValueError("Expected a numeric desktop version")
    return tuple(map(int, version.split(".")))


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def stage(folder, version, keyring, work):
    """Verify a private copy, including the exact platform and version in its name."""
    suffix = "windows" if WINDOWS else "linux"
    name = f"{NAME}-{version}-{suffix}-x64.{TYPE}"
    target = work / version
    target.mkdir()
    for item in ("SHA256SUMS", "SHA256SUMS.asc", name):
        source = folder / item
        if not source.is_file() or source.is_symlink():
            raise ValueError(f"Missing regular file: {item}")
        shutil.copyfile(source, target / item)
    manifest = target / "SHA256SUMS"
    subprocess.run(["gpgv", "--keyring", keyring.resolve(strict=True),
                    target / "SHA256SUMS.asc", manifest], check=True, timeout=30)
    package = target / name
    expected = f"{digest(package)}  {name}"
    if manifest.read_text(encoding="ascii").splitlines().count(expected) != 1:
        raise ValueError("Package does not match signed manifest")
    return package


def install(package, remove=False):
    if WINDOWS:
        command = [Path(os.environ["SystemRoot"]) / "System32/msiexec.exe",
                   "/x" if remove else "/i", package, "/qn", "/norestart"]
    else:
        # dpkg installs only this local package, including an explicit downgrade.
        command = ["sudo", "dpkg", "--install", package]
    subprocess.run(command, check=True)


@contextmanager
def lock(path):
    with path.open("a+b") as stream:
        if WINDOWS:
            import msvcrt
            stream.seek(0)
            msvcrt.locking(stream.fileno(), msvcrt.LK_NBLCK, 1)
        else:
            import fcntl
            fcntl.flock(stream, fcntl.LOCK_EX | fcntl.LOCK_NB)
        yield


def update(old, new, previous, candidate, directory, recover=False, check=installed):
    if not (number("0.1.1") <= number(old) < number(new)):
        raise ValueError("Upgrade requires a safe previous version and a newer candidate")
    directory.mkdir(mode=0o700, parents=True, exist_ok=True)
    journal = directory / "pending.json"
    pair = {old: digest(previous), new: digest(candidate)}
    with lock(directory / "update.lock"), tempfile.TemporaryDirectory() as temporary:
        scratch = Path(temporary)

        def rollback():
            current = versions()
            if current not in ([], [new], [old]):
                raise RuntimeError("Unexpected installation, refusing to replace it")
            if WINDOWS and current == [new]:
                install(candidate, remove=True)
            install(previous)
            check(old, scratch / "restored")
            journal.unlink()

        if recover:
            if json.loads(journal.read_text(encoding="ascii")) != pair:
                raise RuntimeError("Recovery requires the original verified packages")
            rollback()
            return
        if journal.exists():
            raise RuntimeError("Interrupted update: use recover with the original packages")
        check(old, scratch / "before")
        pending = directory / "pending.tmp"
        with pending.open("w", encoding="ascii") as output:
            json.dump(pair, output)
            output.flush()
            os.fsync(output.fileno())
        pending.replace(journal)
        try:
            install(candidate)
            check(new, scratch / "after")
        except Exception as failure:
            try:
                rollback()
            except Exception as error:
                raise RuntimeError("Recovery incomplete. Close the app and run recover.") from error
            raise RuntimeError(f"Update failed. Restored {old}.") from failure
        journal.unlink()


def main():
    parser = argparse.ArgumentParser(description="Close OpenBullet Desktop before continuing.")
    parser.add_argument("action", choices=("apply", "recover"))
    parser.add_argument("old")
    parser.add_argument("new")
    parser.add_argument("releases", type=Path, help="Local directory with a subdirectory for each version")
    parser.add_argument("keyring", type=Path, help="Dedicated trusted release keyring for gpgv")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as temporary:
        packages = []
        for version in (args.old, args.new):
            number(version)
            packages.append(stage(args.releases / version, version, args.keyring, Path(temporary)))
        update(args.old, args.new, *packages, Path.home() / ".openbullet-desktop-update",
               recover=args.action == "recover")
        print("Verified installed version", args.old if args.action == "recover" else args.new)


if __name__ == "__main__":
    main()
