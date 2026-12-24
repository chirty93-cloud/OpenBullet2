"""Native package registration and headless checks shared by CI and the updater."""
import os
from pathlib import Path
import platform
import shutil
import subprocess

NAME = "OpenBulletDesktop"
WINDOWS = platform.system() == "Windows"
TYPE = "msi" if WINDOWS else "deb"


def run(*args, **kwargs):
    label = Path(args[0]).name
    if label.startswith("jpackage"):
        label += " " + args[2]
    print("Running", label, flush=True)
    result = subprocess.run(args, timeout=300, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, **kwargs)
    output = result.stdout.decode(errors="replace").strip()
    if output:
        print(output)
    if result.returncode:
        detail = " ".join(output.splitlines())[-900:]
        raise RuntimeError(f"{label} exited with {result.returncode}: {detail}")


def verify(image, scratch, signatures=None):
    """The native process must render a scene, load JDBC and use crypto from its own runtime."""
    launcher = image / (NAME + ".exe" if WINDOWS else "bin/" + NAME)
    runtime = image / "runtime" if WINDOWS else image / "lib/runtime"
    env = os.environ.copy()
    for key in ("JAVA_HOME", "JRE_HOME", "CLASSPATH", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS"):
        env.pop(key, None)
    env["PATH"] = str(Path(os.environ["SYSTEMROOT"]) / "System32") if WINDOWS else ""
    scratch.mkdir()
    if signatures:
        shutil.copytree(signatures, scratch / "release-signatures")
    run(launcher, "--verify-bundle", scratch, env=env, cwd=scratch)
    if signatures and not (scratch / "signature-verified").is_file():
        raise RuntimeError("Bundled OpenPGP verification did not finish")
    marker = scratch / "verified"
    if not marker.is_file():
        raise RuntimeError(f"Native verification did not finish in {scratch.name}")
    home = Path(marker.read_text(encoding="utf-8"))
    if not home.samefile(runtime):
        raise RuntimeError("The launcher used an external Java runtime")
    print("Verified bundled JVM, JavaFX, SQLite and encrypted history", flush=True)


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


def installed(version, scratch):
    actual = versions()
    if actual != [version]:
        raise RuntimeError(f"Expected one installed version {version}, found {actual}")
    if WINDOWS:
        image = Path(os.environ["LOCALAPPDATA"]) / NAME
        config = image / "app" / (NAME + ".cfg")
    else:
        image = Path("/opt/openbullet-desktop")
        config = image / "lib/app" / (NAME + ".cfg")
    if f"java-options=-Djpackage.app-version={version}" not in config.read_text().splitlines():
        raise RuntimeError(f"Unexpected installed launcher configuration for {version}")
    verify(image, scratch)
    return image
