"""Linux process-level E2E for Core settings, EF migrations, recovery and diagnostics."""
from contextlib import closing
import ctypes
import errno
import json
import os
from pathlib import Path
import resource
import shutil
import socket
import sqlite3
import subprocess
import sys
import tempfile
import time

HERE = Path(__file__).resolve().parent
JAVA = HERE.parents[1]


def require(condition, reason):
    if not condition:
        raise RuntimeError(reason)


def deny_network():
    # Allow local runtime IPC only. Inherited by all processes, including dotnet and java.
    sec = ctypes.CDLL("libseccomp.so.2")
    sec.seccomp_init.restype = ctypes.c_void_p
    context = ctypes.c_void_p(sec.seccomp_init(0x7fff0000))  # SCMP_ACT_ALLOW
    require(context.value, "seccomp initialization failed")

    class Comparison(ctypes.Structure):
        _fields_ = [("index", ctypes.c_uint), ("op", ctypes.c_int),
                    ("value", ctypes.c_uint64), ("mask", ctypes.c_uint64)]

    try:
        # SCMP_CMP_NE on socket domain, plus no io_uring socket creation.
        domain = Comparison(0, 1, socket.AF_UNIX, 0)
        for name in (b"socket", b"io_uring_setup"):
            number = sec.seccomp_syscall_resolve_name(name)
            require(number >= 0, "Unsupported syscall filter")
            count = int(name == b"socket")
            require(sec.seccomp_rule_add_array(context, 0x50000 | errno.EPERM, number,
                                               count, ctypes.byref(domain)) == 0, "Filter rule failed")
        require(sec.seccomp_load(context) == 0, "Unable to install sandbox")
    finally:
        sec.seccomp_release(context)
    for family in (socket.AF_INET, socket.AF_INET6):
        try:
            with socket.socket(family):
                raise RuntimeError("IP socket unexpectedly permitted")
        except PermissionError as error:
            require(error.errno == errno.EPERM, "Unexpected socket error")


def observe(side, phase, **metrics):
    print(json.dumps(dict(side=side, phase=phase, **metrics)), flush=True)


def check_database(path):
    with closing(sqlite3.connect(path.as_uri() + "?mode=ro", uri=True)) as db:
        require(db.execute("PRAGMA integrity_check").fetchall() == [("ok",)], "SQLite integrity")
        require(not db.execute("PRAGMA foreign_key_check").fetchall(), "Foreign key violation")
        return db.execute("SELECT MigrationId FROM __EFMigrationsHistory ORDER BY MigrationId").fetchall()


def run(root):
    home = root / "home"
    home.mkdir()
    env = {k: os.environ[k] for k in ("PATH", "JAVA_HOME", "DOTNET_ROOT") if k in os.environ}
    env.update(HOME=str(home), TMPDIR=str(root), DOTNET_CLI_HOME=str(home), LANG="C.UTF-8",
               DOTNET_EnableDiagnostics="0", DOTNET_CLI_TELEMETRY_OPTOUT="1", XDG_DATA_HOME=str(home))
    target = JAVA / "openbullet-migration/target"
    jar, = target.glob("openbullet-migration-*.jar")
    java = ["java", "-Duser.home=" + str(home), "-Djava.io.tmpdir=" + str(root),
            "--enable-native-access=ALL-UNNAMED"]
    cp = str(target / "lib/*") + os.pathsep + str(root)
    core = ["dotnet", HERE / "bin/Debug/net10.0/CoreE2E.dll"]
    probe = java + ["-cp", cp, "CoreProbe"]

    def invoke(phase, cmd, code=0):
        start = time.monotonic()
        observe("observer", phase, started=True)
        before = resource.getrusage(resource.RUSAGE_CHILDREN)
        peak = None
        ticks = os.sysconf("SC_CLK_TCK")
        previous_cpu, previous_time = 0, start
        with subprocess.Popen(cmd, cwd=root, env=env, stdin=subprocess.DEVNULL,
                              stdout=subprocess.PIPE, stderr=subprocess.PIPE) as child:
            proc = Path("/proc") / str(child.pid)
            try:
                while True:
                    remaining = start + 90 - time.monotonic()
                    if remaining <= 0:
                        raise subprocess.TimeoutExpired(cmd, 90)
                    try:
                        stdout, stderr = child.communicate(timeout=min(0.05 if peak is None else 0.2, remaining))
                        break
                    except subprocess.TimeoutExpired:
                        try:
                            fields = (proc / "stat").read_text().rsplit(")", 1)[1].split()
                            cpu = round((int(fields[11]) + int(fields[12])) * 1000 / ticks)
                            rss = int(fields[21]) * os.sysconf("SC_PAGE_SIZE") // 1024
                            peak = max(peak or 0, rss)
                            now = time.monotonic()
                            if now - start < 4 or now - previous_time >= 10:
                                percent = round((cpu - previous_cpu) / (10 * (now - previous_time)))
                                observe("observer", phase, cpuMs=cpu, cpuPercent=percent, rssKiB=rss)
                                previous_cpu, previous_time = cpu, now
                        except (OSError, ValueError, IndexError):
                            pass  # The process may already have exited.
            finally:
                if child.poll() is None:
                    child.kill()
                    child.wait()
            result = subprocess.CompletedProcess(cmd, child.returncode, stdout, stderr)
        after = resource.getrusage(resource.RUSAGE_CHILDREN)
        cpu = round((after.ru_utime + after.ru_stime - before.ru_utime - before.ru_stime) * 1000)
        observe("observer", phase, exit=result.returncode, expected=code, ms=round((time.monotonic()-start)*1000),
                cpuMs=cpu, peakKiB=peak)
        if result.returncode != code:
            # Do not log paths, profile values, command arguments or raw subprocess output.
            raise RuntimeError(f"{phase} returned {result.returncode}, expected {code}")
        return result

    def phase(side, action):
        result = invoke(action, [*(core if side == "core" else probe), action])
        require(result.stdout.decode().strip() == side + ":" + action, "No phase acknowledgement")
        observe(side, action, acknowledged=True)

    invoke("compile-probe", ["javac", "-proc:none", "-cp", cp, "-d", root, HERE / "CoreProbe.java"])
    fixtures = root / "fixtures"
    invoke("migrate", ["dotnet", HERE.parent / "EmptyCore/bin/Debug/net10.0/EmptyCore.dll", fixtures])
    reference = fixtures / "reference.db"
    ids = check_database(reference)
    require(len(ids) > 1, "Missing EF migration chain")
    for step in range(1, len(ids)):
        require(check_database(fixtures / f"stage-{step}.db") == ids[:step], "Wrong EF stage")
        require(check_database(fixtures / f"resumed-{step}.db") == ids, "EF resume failed")
    observe("observer", "migration-history", migrations=len(ids), resumed=len(ids)-1)

    data = root / "Dane Łódź"
    settings = data / "OpenBulletSettings.json"
    phase("core", "create")
    original = json.loads(settings.read_text(encoding="utf-8-sig"))
    phase("java", "edit")
    changed = json.loads(settings.read_text(encoding="utf-8-sig"))
    require(changed["GeneralSettings"]["Culture"] == "pl", "Edit not persisted")
    require(original["SecuritySettings"] == changed["SecuritySettings"], "Unexpected settings change")
    phase("core", "changed")
    phase("java", "undo")
    phase("core", "restored")
    require(json.loads(settings.read_text(encoding="utf-8-sig")) == original, "Profile mismatch after undo")
    observe("observer", "profile-roundtrip", valid=True)

    database = data / "OpenBullet.db"
    shutil.copyfile(fixtures / "source.db", database)
    marker = (41, "2000-01-01 00:00:00")
    with closing(sqlite3.connect(database)) as db:
        with db:
            db.execute("INSERT INTO Guests(Id, AccessExpiration) VALUES (?, ?)", marker)
    source = database.read_bytes()

    def check_recovery():
        require(check_database(database) == ids, "Recovery lost migrations")
        with closing(sqlite3.connect(database.as_uri() + "?mode=ro", uri=True)) as db:
            require(db.execute("SELECT Id, AccessExpiration FROM Guests").fetchall() == [marker],
                    "Recovery lost synthetic row")
        observe("observer", "recovered", syntheticRows=1, migrations=len(ids))

    config = root / "appsettings.json"
    config.write_text(json.dumps({"Settings": {"UserDataFolder": data.name},
        "ConnectionStrings": {"DefaultConnection": f"Data Source={data.name}/OpenBullet.db;"}}))
    phase("java", "backup")
    damaged = bytearray((root / "snapshot.enc").read_bytes())
    damaged[-1] ^= 1
    (root / "damaged.enc").write_bytes(damaged)
    phase("java", "reject")
    require(not (root / "rejected.db").exists(), "Failed restore left output")
    require(database.read_bytes() == source, "Source changed")
    database.rename(root / "before.db")
    phase("java", "restore")
    check_recovery()

    def report(host, valid, *extra, invalid_id=False):
        before = database.read_bytes()
        result = invoke("report-" + host, java + ["-jar", jar, "report", host, root, reference, *extra],
                        0 if valid else 1)
        payload = json.loads(result.stdout)
        require(payload["valid"] is valid, "Unexpected diagnostic status")
        require(before == database.read_bytes(), "Diagnostics modified database")
        if invalid_id:
            require(payload["integrity"]["invalidIds"] == 1, "Missing out-of-range ID")
        if valid:
            for key in ("diagnose", "integrity"):
                require(payload[key] == dict(status="passed", tablesChecked=7, invalidIds=0,
                                             foreignKeyViolations=0), "Incomplete checks")
        observe("java", "report-" + host, valid=valid)

    for host in ("native", "web"):
        for suffix, prefix in [("html", b"<!"), ("pdf", b"%PDF"), ("md", b"#")]:
            output = root / f"{host}.{suffix}"
            report(host, True, "--history", host, "--export", output)
            content = output.read_bytes()
            require(content.startswith(prefix) and b"private-marker" not in content, "Invalid export")
        history = java + ["-jar", jar, "verify-history", host]
        verified = invoke("verify-" + host, history)
        require(json.loads(verified.stdout)["reportsVerified"] == 3, "Missing reports")
        with (root / host / "report-0000000001.json").open("ab") as file:
            file.write(b" ")
        rejected = invoke("tamper-" + host, history, 1)
        require(json.loads(rejected.stdout)["valid"] is False, "Tampering not detected")
    with closing(sqlite3.connect(database)) as db:
        with db:
            db.execute("UPDATE Guests SET Id = 2147483648")
    report("native", False, invalid_id=True)
    database.write_bytes(b"synthetic damaged database")
    report("native", False)
    report("web", False)
    phase("java", "restore")
    check_recovery()
    report("native", True)
    report("web", True)
    require(not (root / "UserData").exists(), "Unexpected fallback profile")


if __name__ == "__main__":
    require(sys.platform == "linux", "Requires Linux and libseccomp")
    require(len(sys.argv) == 2 and HERE == Path("/suite/tools/CoreE2E"), "Use run.py")
    marker = Path("/tmp") / Path(sys.argv[1]).name
    require(not marker.exists(), "Host temporary directory visible")
    marker.mkdir()
    (marker / "inside").write_bytes(b"private")
    require(not any(Path(p).exists() for p in ("/workspace", "/home", "/etc/passwd", "/root")),
            "Host directories visible")
    for path in (Path("/"), HERE, JAVA / "openbullet-migration/target/lib", Path("/jdk"), Path("/dotnet/host")):
        require(os.statvfs(path).f_flag & os.ST_RDONLY, "Writable runtime mount")
    os.umask(0o077)
    deny_network()
    observe("observer", "sandbox", ipSockets=False, isolated=True)
    with tempfile.TemporaryDirectory(prefix="core-e2e-") as directory:
        run(Path(directory).resolve())
    require(not Path(directory).exists(), "Sandbox cleanup failed")
    observe("observer", "worker-cleanup", cleaned=True)
