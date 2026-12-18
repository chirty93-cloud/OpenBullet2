"""Exercise the packaged CLI on disposable EF Core fixtures from the CI matrix."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


def verify(fixtures, language, country, timezone):
    target = Path(__file__).resolve().parents[1] / "openbullet-migration" / "target"
    jar, = target.glob("openbullet-migration-*.jar")
    command = ["java", f"-Duser.language={language}", f"-Duser.country={country}",
               f"-Duser.timezone={timezone}", "-jar", str(jar), "report"]
    success = {"status": "passed", "tablesChecked": 7, "invalidIds": 0, "foreignKeyViolations": 0}
    with tempfile.TemporaryDirectory() as temp:
        base = Path(temp) / "Test directory"
        data = base / "Dane Łódź"
        data.mkdir(parents=True)
        (base / "appsettings.json").write_text(json.dumps({
            "Settings": {"UserDataFolder": data.name},
            "ConnectionStrings": {"DefaultConnection": f"Data Source={Path(data.name) / 'OpenBullet.db'};"}
        }, ensure_ascii=False), encoding="utf-8")
        database = data / "OpenBullet.db"
        shutil.copyfile(fixtures / "source.db", database)
        reference = fixtures.resolve() / "reference.db"
        for host in ("native", "web"):
            result = subprocess.run(command + [host, base.name, reference], cwd=temp,
                                    capture_output=True, timeout=60)
            if result.returncode:
                raise RuntimeError(f"{host} exited with code {result.returncode}")
            expected = {"command": "report", "host": host.upper(), "valid": True,
                        "config": {"status": "passed"}, "diagnose": success, "integrity": success}
            if json.loads(result.stdout) != expected or b"READY" not in result.stderr:
                raise RuntimeError(f"Unexpected {host} report or diagnostic stream")
            (target / f"report-{host}.json").write_bytes(result.stdout)
        if database.read_bytes() != (fixtures / "source.db").read_bytes():
            raise RuntimeError("Database changed during diagnostics")
        # Exercise self-reference without passing the configured filename through the launcher.
        reference = base / "reference.db"
        reference.hardlink_to(database)
        result = subprocess.run(command + ["native", base.name, reference], cwd=temp,
                                capture_output=True, timeout=60)
        if result.returncode != 1 or json.loads(result.stdout)["valid"] is not False:
            raise RuntimeError("Self-reference was not rejected")


if __name__ == "__main__":
    try:
        verify(Path(sys.argv[1]), *sys.argv[2:])
    except Exception as failure:
        import traceback
        line = traceback.extract_tb(failure.__traceback__)[-1].lineno
        detail = str(failure) if isinstance(failure, RuntimeError) else type(failure).__name__
        print(f"::error::CLI verification line {line}: {detail}", flush=True)
        raise
