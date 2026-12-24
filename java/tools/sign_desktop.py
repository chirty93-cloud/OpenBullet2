"""Sign final installer digests in a disposable GPG home on the release runner."""
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


def sign(version, directory):
    fingerprint = os.environ["DESKTOP_GPG_FINGERPRINT"]
    if not re.fullmatch(r"[A-F0-9]{40}", fingerprint) or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Invalid signing fingerprint or installer version")
    key = os.environ.pop("DESKTOP_GPG_KEY")
    password = os.environ.pop("DESKTOP_GPG_PASSPHRASE")
    if not key or not password:
        raise ValueError("Release signing credentials required")
    files = [directory / f"OpenBulletDesktop-{version}-{suffix}"
             for suffix in ("linux-x64.deb", "windows-x64.msi")]
    if any(p.is_symlink() or not p.is_file() or not p.stat().st_size for p in files):
        raise ValueError("Expected two nonempty installers")
    with tempfile.TemporaryDirectory() as home:
        env = dict(os.environ, GNUPGHOME=home)

        def run(*cmd, data=None):
            subprocess.run(cmd, check=True, input=data, text=True, env=env, cwd=directory, timeout=90)

        try:
            run("gpg", "--batch", "--import", data=key)
            with (directory / "SHA256SUMS").open("x", encoding="ascii", newline="\n") as checksums:
                for file in files:
                    checksums.write(f"{hashlib.sha256(file.read_bytes()).hexdigest()}  {file.name}\n")
            run("gpg", "--batch", "--pinentry-mode", "loopback", "--passphrase-fd", "0",
                "--local-user", fingerprint, "--digest-algo", "SHA256", "--armor", "--detach-sign",
                "SHA256SUMS", data=password + "\n")
            run("gpg", "--batch", "--verify", "SHA256SUMS.asc", "SHA256SUMS")
            run("sha256sum", "--check", "SHA256SUMS")
        finally:
            run("gpgconf", "--kill", "gpg-agent")


if __name__ == "__main__":
    sign(sys.argv[1], Path(sys.argv[2]))
