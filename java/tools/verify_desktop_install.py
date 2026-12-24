"""Destructive installer tests restricted to clean GitHub-hosted CI runners."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import traceback

from package_desktop import JAVA, NAME, TARGET, TYPE, WINDOWS, verify, run

PREVIOUS = "0.1.0"
VERSION = (TARGET.parent / "installer-version.txt").read_text().strip()


def package(folder, version):
    platform = "windows" if WINDOWS else "linux"
    path = folder / f"{NAME}-{version}-{platform}-x64.{TYPE}"
    expected = path.with_suffix("." + TYPE + ".sha256").read_text().split()[0]
    if hashlib.sha256(path.read_bytes()).hexdigest() != expected:
        raise RuntimeError("Installer checksum mismatch")
    return path


def versions():
    if WINDOWS:
        import winreg
        found = []
        for hive in (winreg.HKEY_CURRENT_USER, winreg.HKEY_LOCAL_MACHINE):
            for view in (winreg.KEY_WOW64_32KEY, winreg.KEY_WOW64_64KEY):
                try:
                    key = winreg.OpenKey(hive, r"Software\Microsoft\Windows\CurrentVersion\Uninstall",
                                         0, winreg.KEY_READ | view)
                except FileNotFoundError:
                    continue
                with key:
                    for i in range(winreg.QueryInfoKey(key)[0]):
                        product = winreg.EnumKey(key, i)
                        try:
                            with winreg.OpenKey(key, product, 0, winreg.KEY_READ | view) as item:
                                if winreg.QueryValueEx(item, "DisplayName")[0] == NAME:
                                    found.append((product, winreg.QueryValueEx(item, "DisplayVersion")[0]))
                        except FileNotFoundError:
                            continue
        return sorted(v for _, v in set(found))
    result = subprocess.run(["dpkg-query", "-W", "-f=${Status} ${Version}", "openbullet-desktop"],
                            capture_output=True, text=True)
    return [result.stdout.split()[-1]] if result.stdout.startswith("install ok installed ") else []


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


def installed(version, scratch):
    actual = versions()
    if actual != [version]:
        raise RuntimeError(f"Expected one installed version {version}, found {actual}")
    if WINDOWS:
        matches = list(Path(os.environ["LOCALAPPDATA"]).rglob(NAME + ".exe"))
        # The packaging work directory has already been removed.
        if len(matches) != 1:
            raise RuntimeError(f"Expected one per-user launcher, found {len(matches)}")
        image = matches[0].parent
        config = image / "app" / (NAME + ".cfg")
    else:
        image = Path("/opt/openbullet-desktop")
        config = image / "lib/app" / (NAME + ".cfg")
    if f"java-options=-Djpackage.app-version={version}" not in config.read_text().splitlines():
        raise RuntimeError(f"Unexpected installed launcher configuration for {version}")
    verify(image, scratch)
    return image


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
        change(upgrade)
        profile = upgraded_profile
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
        print(f"Verified {PREVIOUS} -> {VERSION} -> uninstall, preserved {len(expected)} user files")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"::error::Installer lifecycle line {traceback.extract_tb(error.__traceback__)[-1].lineno}: "
              + " ".join(str(error).splitlines())[-900:])
        raise
