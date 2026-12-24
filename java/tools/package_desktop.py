"""Build and smoke-test the native desktop installer on its target platform (JDK 27)."""
import hashlib
import os
from pathlib import Path
import platform
import re
import shutil
import subprocess
import tempfile
from xml.sax.saxutils import quoteattr

JAVA = Path(__file__).resolve().parents[1]
TARGET = JAVA / "openbullet-desktop-settings" / "target"
NAME = "OpenBulletDesktop"
WINDOWS = platform.system() == "Windows"
TYPE = "msi" if WINDOWS else "deb"
JDK = Path(os.environ["JAVA_HOME"])
MODULES = ("java.desktop,java.sql,java.logging,java.management,java.naming,java.xml,"
           "jdk.jfr,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.charsets,jdk.zipfs")


def tool(name):
    return JDK / "bin" / (name + ".exe" if WINDOWS else name)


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


def verify(image, scratch):
    """The native process must render a scene, load JDBC and use crypto from its own runtime."""
    launcher = image / (NAME + ".exe" if WINDOWS else "bin/" + NAME)
    runtime = image / "runtime" if WINDOWS else image / "lib/runtime"
    env = os.environ.copy()
    for key in ("JAVA_HOME", "JRE_HOME", "CLASSPATH", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS"):
        env.pop(key, None)
    env["PATH"] = str(Path(os.environ["SYSTEMROOT"]) / "System32") if WINDOWS else ""
    scratch.mkdir()
    run(launcher, "--verify-bundle", scratch, env=env, cwd=scratch)
    marker = scratch / "verified"
    if not marker.is_file():
        raise RuntimeError(f"Native verification did not finish in {scratch.name}")
    home = Path(marker.read_text(encoding="utf-8"))
    if not home.samefile(runtime):
        raise RuntimeError("The launcher used an external Java runtime")
    print("Verified bundled JVM, JavaFX, SQLite and encrypted history", flush=True)


def extract(installer, target):
    target.mkdir()
    if WINDOWS:
        log = target.parent / "msi.log"
        # msiexec needs quotes around the property value, not around the
        # complete TARGETDIR argument. Wait on the process, not inherited pipes.
        command = (f'msiexec.exe /a "{installer}" /qn /norestart '
                   f'TARGETDIR="{target}" /L*v "{log}"')
        try:
            subprocess.run(command, check=True, timeout=90, stdin=subprocess.DEVNULL,
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            if log.is_file():
                lines = log.read_text(errors="replace").splitlines()
                summary = [line for line in lines if "return value 3" in line.lower() or "Error " in line]
                raise RuntimeError("MSI extraction: " + " ".join((summary or lines)[-5:])[-800:]) from error
            raise
        matches = list(target.rglob(NAME + ".exe"))
        if len(matches) != 1:
            raise RuntimeError("Expected one native launcher in the MSI")
        return matches[0].parent
    run("dpkg-deb", "--extract", installer, target)
    return target / "opt/openbullet-desktop"


def profile_action(work):
    """Use the current JDK's WiX template and run before legacy MSI cleanup."""
    resources = work / "resources"
    resources.mkdir()
    run("cmd.exe", "/d", "/c", JAVA / "tools/build_profile_action.cmd", cwd=resources)
    # Temurin can ship a linkable runtime image without a separate jmods tree.
    run(tool("jimage"), "extract", "--dir", work / "templates", "--include",
        "glob:**/main.wxs", JDK / "lib/modules")
    template = (work / "templates/jdk.jpackage/jdk/jpackage/internal/resources/main.wxs").read_text(
        encoding="utf-8")
    binary = quoteattr(str(resources / "profile.dll"))
    hooks = {
        "<InstallExecuteSequence>": f"""<Binary Id="ProfileDll" SourceFile={binary}/>
    <CustomAction Id="PreserveProfile" BinaryKey="ProfileDll" DllEntry="PreserveProfile"
                  Execute="immediate" Return="check"/>
    <InstallExecuteSequence>""",
        '<RemoveExistingProducts Before="CostInitialize"/>':
            '<Custom Action="PreserveProfile" Before="RemoveExistingProducts">NOT Installed AND JP_UPGRADABLE_FOUND</Custom>\n'
            '      <RemoveExistingProducts Before="CostInitialize"/>',
    }
    for marker, replacement in hooks.items():
        if template.count(marker) != 1:
            raise RuntimeError("Review updated jpackage MSI sequence before packaging")
        template = template.replace(marker, replacement)
    (resources / "main.wxs").write_text(template, encoding="utf-8")
    return resources


def build():
    if platform.system() not in ("Windows", "Linux") or platform.machine().lower() not in ("x86_64", "amd64"):
        raise RuntimeError("Build on Linux x64 or Windows x64")
    version = (TARGET.parent / "installer-version.txt").read_text(encoding="ascii").strip()
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Expected a numeric three-part installer version")
    jar, = TARGET.glob("openbullet-desktop-settings-*.jar")
    output = TARGET / "installers"
    output.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="desktop-") as temp:
        work = Path(temp)
        inputs = work / "input"
        shutil.copytree(TARGET / "lib", inputs / "lib")
        # Only JavaFX belongs on the module path. Keep JDBC and other service
        # providers on the class path declared in the main JAR manifest.
        fx = inputs / "fx"
        fx.mkdir()
        for module in ("base", "graphics", "controls"):
            classifier = "win" if WINDOWS else "linux"
            library, = (inputs / "lib").glob(f"javafx-{module}-*-{classifier}.jar")
            library.rename(fx / library.name)
        shutil.copy2(jar, inputs)
        shutil.copy2(JAVA.parent / "LICENSE", inputs / "LICENSE.txt")
        runtime = work / "runtime"
        run(tool("jlink"), "--module-path", JDK / "jmods", "--add-modules", MODULES,
            "--strip-debug", "--no-header-files", "--no-man-pages", "--strip-native-commands",
            "--compress=zip-6", "--output", runtime)
        common = ["--name", NAME, "--app-version", version, "--vendor", "OpenBullet",
                  "--description", "Local desktop settings and database diagnostics"]
        run(tool("jpackage"), "--type", "app-image", *common, "--input", inputs,
            "--main-jar", jar.name, "--main-class", "org.openbullet.desktop.DesktopSettings",
            "--runtime-image", runtime, "--dest", work / "image",
            "--java-options", "--module-path=$APPDIR/fx",
            "--java-options", "--add-modules=javafx.controls",
            "--java-options", "--enable-native-access=javafx.graphics,ALL-UNNAMED")
        image = work / "image" / NAME
        verify(image, work / "test image")
        if WINDOWS:
            options = ["--resource-dir", profile_action(work), "--win-per-user-install", "--win-menu", "--win-shortcut",
                       "--win-upgrade-uuid", "e98940cc-7480-4b44-8d74-8a6c64ba2776"]
        else:
            options = ["--linux-package-name", "openbullet-desktop", "--linux-shortcut",
                       "--license-file", JAVA.parent / "LICENSE", "--linux-app-category", "utils",
                       "--linux-package-deps", "libgtk-3-0 | libgtk-3-0t64"]
        run(tool("jpackage"), "--type", TYPE, *common, "--app-image", image,
            "--dest", work / "packages", *options)
        package, = (work / "packages").glob("*." + TYPE)
        extracted = extract(package, work / "extracted")
        verify(extracted, work / "test extraction")
        name = f"{NAME}-{version}-{platform.system().lower()}-x64.{TYPE}"
        destination = output / name
        shutil.copy2(package, destination)
        digest = hashlib.sha256(destination.read_bytes()).hexdigest()
        (output / (name + ".sha256")).write_text(f"{digest}  {name}\n", encoding="ascii", newline="\n")
        print(destination, digest)


if __name__ == "__main__":
    try:
        build()
    except Exception as error:
        if os.environ.get("GITHUB_ACTIONS"):
            import traceback
            for cause in traceback.TracebackException.from_exception(error).format(chain=True):
                detail = " ".join(cause.splitlines()).strip().replace("%", "%25")
                if detail and not detail.startswith("Traceback"):
                    print(f"::error::{detail[:1100]}", flush=True)
        raise
