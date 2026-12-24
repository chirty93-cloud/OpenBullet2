"""Destructive installer tests restricted to clean GitHub-hosted CI runners."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import traceback

from package_desktop import TARGET
from desktop_runtime import NAME, TYPE, WINDOWS, installed, versions, run

from update_desktop import update

STABLE = "0.1.1"
PREVIOUS = "0.1.0"
VERSION = (TARGET.parent / "installer-version.txt").read_text().strip()


def package(folder, version):
    platform = "windows" if WINDOWS else "linux"
    path = folder / f"{NAME}-{version}-{platform}-x64.{TYPE}"
    expected = path.with_suffix("." + TYPE + ".sha256").read_text().split()[0]
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise RuntimeError("Installer checksum mismatch")
    return path


def change(installer, remove=False):
    if WINDOWS:
        action = "/x" if remove else "/i"
        log = Path(os.environ["RUNNER_TEMP"]) / "install-msi.log"
        cmd = f'msiexec.exe {action} "{installer}" /qn /norestart /L*v "{log}"'
        try:
            subprocess.run(cmd, check=True, timeout=150)
        except subprocess.SubprocessError as error:
            lines = log.read_text(errors="replace").splitlines() if log.exists() else []
            detail = [line for line in lines if "Error " in line or "Return value 3" in line]
            raise RuntimeError(f"MSI {action} {error} {detail[-3:]}") from error
    elif remove:
        run("sudo", "apt-get", "purge", "-y", "openbullet-desktop")
    else:
        run("sudo", "apt-get", "install", "-y", "--no-install-recommends", installer)


def snapshot(profile):
    return {p.relative_to(profile): hashlib.sha256(p.read_bytes()).digest()
            for p in profile.rglob("*") if p.is_file()}


def check_data(profile, expected):
    if snapshot(profile) != expected:
        raise RuntimeError("User data changed during installation lifecycle")


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true" or os.environ.get("DESKTOP_RUNNER_KIND") != "github-hosted":
        raise RuntimeError("Use a disposable GitHub-hosted runner")
    baseline = package(Path(sys.argv[1]).resolve(), PREVIOUS)
    stable = package(Path(sys.argv[2]).resolve(), STABLE)
    upgrade = package(TARGET / "installers", VERSION)
    if WINDOWS:
        base = Path(os.environ["LOCALAPPDATA"])
    else:
        base = Path(os.environ.get("XDG_DATA_HOME") or Path.home() / ".local/share")
    profile = base / NAME / "UserData"
    upgraded_profile = base / "OpenBulletDesktopData/UserData" if WINDOWS else profile
    if versions() or profile.exists() or upgraded_profile.exists():
        raise RuntimeError("Installation or profile already exists")
    with tempfile.TemporaryDirectory() as work:
        work = Path(work)
        change(baseline)
        old = installed(PREVIOUS, work / "before")
        shutil.copytree(TARGET.parent / "examples", profile)
        shutil.copy2(work / "before/data/PreferenceHistory.enc", profile)
        shutil.copy2(Path(os.environ["RUNNER_TEMP"]) / "empty-core/reference.db", profile / "OpenBullet.db")
        (profile / "dane użytkownika.txt").write_text("Łódź", encoding="utf-8")
        expected = snapshot(profile)
        change(stable)
        profile = upgraded_profile
        check_data(profile, expected)
        state = work / "state"

        def fail_after_install(version, scratch):
            installed(version, scratch)
            if version == VERSION:
                raise RuntimeError("Injected post-install failure")

        try:
            update(STABLE, VERSION, stable, upgrade, state, check=fail_after_install)
        except RuntimeError as error:
            if str(error.__cause__) != "Injected post-install failure":
                raise
        else:
            raise RuntimeError("Failed update was accepted")
        if versions() != [STABLE] or (state / "pending.json").exists():
            raise RuntimeError("Failed upgrade did not restore the previous installation")
        check_data(profile, expected)
        update(STABLE, VERSION, stable, upgrade, state)
        new = installed(VERSION, work / "after")
        if not Path((work / "after/profile").read_text(encoding="utf-8")).samefile(profile):
            raise RuntimeError("Unexpected data directory after upgrade")
        check_data(profile, expected)
        change(upgrade, remove=True)
        for path in (old, new):
            if (path / (NAME + ".exe" if WINDOWS else "bin/" + NAME)).exists():
                raise RuntimeError("Launcher remained after uninstall")
            if (path / ("runtime" if WINDOWS else "lib/runtime")).exists():
                raise RuntimeError("Java runtime remained after uninstall")
        if versions():
            raise RuntimeError("Installer registration remained after uninstall")
        check_data(profile, expected)
        print(f"Verified {PREVIOUS} -> {STABLE} -> {VERSION} -> rollback -> {VERSION} -> uninstall, preserved {len(expected)} user files")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        for detail in traceback.format_exception(error):
            if detail.strip().startswith(("RuntimeError:", "subprocess.", "FileNotFoundError:")):
                print("::error::" + " ".join(detail.splitlines())[-900:])
        print(f"::error::Installer lifecycle line {traceback.extract_tb(error.__traceback__)[-1].lineno}: "
              + " ".join(str(error).splitlines())[-900:])
        raise
