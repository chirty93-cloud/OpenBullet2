"""Launch only the fixed Core E2E suite in a disposable Linux mount namespace."""
import json
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile
from threading import Thread

HERE = Path(__file__).resolve().parent
TARGET = HERE.parents[1] / "openbullet-migration/target"


class Cancelled(Exception):
    pass


def launch(marker, pending):
    bwrap = shutil.which("bwrap", path="/usr/bin:/bin")
    if not bwrap:
        raise RuntimeError("bubblewrap is required")
    jdk = Path(shutil.which("javac")).resolve().parents[1]
    dotnet = Path(shutil.which("dotnet")).resolve().parent
    python = Path("/usr/bin/python3").resolve()
    jar, = TARGET.glob("openbullet-migration-*.jar")
    args = [bwrap, "--unshare-all", "--unshare-user", "--disable-userns", "--die-with-parent",
            "--new-session", "--cap-drop", "ALL", "--clearenv", "--hostname", "core-e2e",
            "--proc", "/proc", "--dev", "/dev", "--size", "536870912", "--tmpfs", "/tmp",
            "--symlink", "usr/lib", "/lib", "--symlink", "usr/lib64", "/lib64",
            "--setenv", "PATH", "/jdk/bin:/dotnet:/usr/bin", "--setenv", "JAVA_HOME", "/jdk",
            "--setenv", "DOTNET_ROOT", "/dotnet", "--setenv", "LANG", "C.UTF-8",
            "--setenv", "HOME", "/tmp", "--setenv", "TMPDIR", "/tmp"]
    for source, target in [
        (python, "/usr/bin/python3"), ("/usr/lib/" + python.name, "/usr/lib/" + python.name),
        ("/usr/lib/locale/C.utf8", "/usr/lib/locale/C.utf8"),
        ("/usr/lib/x86_64-linux-gnu", "/usr/lib/x86_64-linux-gnu"), ("/usr/lib64", "/usr/lib64"),
        ("/usr/share/zoneinfo", "/usr/share/zoneinfo"), ("/etc/fonts", "/etc/fonts"),
        ("/usr/share/fonts", "/usr/share/fonts"), (jdk, "/jdk"),
        (dotnet / "dotnet", "/dotnet/dotnet"), (dotnet / "host", "/dotnet/host"),
        (dotnet / "shared/Microsoft.NETCore.App", "/dotnet/shared/Microsoft.NETCore.App"),
        (HERE / "worker.py", "/suite/tools/CoreE2E/worker.py"),
        (HERE / "CoreProbe.java", "/suite/tools/CoreE2E/CoreProbe.java"),
        (jar, "/suite/openbullet-migration/target/" + jar.name),
        (TARGET / "lib", "/suite/openbullet-migration/target/lib"),
    ]:
        args.extend(["--ro-bind", str(source), target])
    for project in ("EmptyCore", "CoreE2E"):
        folder = project + "/bin/Debug/net10.0"
        args.extend(["--ro-bind", str(HERE.parent / folder), "/suite/tools/" + folder])
    args.extend(["--remount-ro", "/", "--chdir", "/tmp", "--", "/usr/bin/python3", "-I", "-B",
                 "/suite/tools/CoreE2E/worker.py", marker.name])
    # Never pass the host log descriptor or inherited stdin to the sandbox.
    with subprocess.Popen(args, stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                          stderr=subprocess.PIPE, text=True, env={"PATH": "/usr/bin:/bin"}) as process:
        # SIGTERM from the desktop stops only this private namespace.
        cancelled = False

        def stop(*_):
            nonlocal cancelled
            cancelled = True
            process.kill()

        signal.signal(signal.SIGTERM, stop)
        if pending():
            stop()
        errors = []
        def drain():
            while chunk := process.stderr.read(2048):
                errors[:] = [(errors[-1] + chunk if errors else chunk)[-1500:]]
        reader = Thread(target=drain, daemon=True)
        reader.start()
        for line in process.stdout:
            print(line, end="", flush=True)
        reader.join()
        code = process.wait()
        signal.signal(signal.SIGTERM, signal.SIG_IGN)
        if cancelled:
            raise Cancelled()
        if code:
            raise RuntimeError("".join(errors) or "Isolated worker failed")


if __name__ == "__main__":
    if len(sys.argv) != 1 or sys.platform != "linux":
        sys.exit("Expected Linux and no arguments")
    stopping = False

    def request_stop(*_):
        global stopping
        stopping = True

    signal.signal(signal.SIGTERM, request_stop)
    try:
        with tempfile.TemporaryDirectory(dir="/tmp", prefix="outer-core-") as directory:
            marker = Path(directory) / "host-only"
            marker.write_bytes(b"outside")
            launch(marker.parent, lambda: stopping)
            if marker.read_bytes() != b"outside" or len(list(marker.parent.iterdir())) != 1:
                raise RuntimeError("Host marker changed")
    except Cancelled:
        print(json.dumps(dict(side="observer", phase="cancelled")), flush=True)
        sys.exit(130)
    except Exception:
        print(json.dumps(dict(side="observer", phase="failed")), flush=True)
        raise
    print(json.dumps(dict(side="observer", phase="complete", cleaned=True)), flush=True)
