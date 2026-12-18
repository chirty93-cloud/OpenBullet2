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
        base = Path(temp) / "Dane Łódź"
        data = base / "UserData"
        data.mkdir(parents=True)
        (base / "appsettings.json").write_text(json.dumps({
            "Settings": {"UserDataFolder": "UserData"},
            "ConnectionStrings": {"DefaultConnection": f"Data Source={Path('UserData') / 'OpenBullet.db'};"}
        }), encoding="utf-8")
        database = data / "OpenBullet.db"
        shutil.copyfile(fixtures / "source.db", database)
        reference = fixtures.resolve() / "reference.db"
        for host in ("native", "web"):
            result = subprocess.run(command + [host, base.name, reference], cwd=temp,
                                    capture_output=True, timeout=60, check=True)
            expected = {"command": "report", "host": host.upper(), "valid": True,
                        "config": {"status": "passed"}, "diagnose": success, "integrity": success}
            if json.loads(result.stdout) != expected or b"READY" not in result.stderr:
                raise RuntimeError(f"Unexpected {host} report or diagnostic stream")
            (target / f"report-{host}.json").write_bytes(result.stdout)
        if database.read_bytes() != (fixtures / "source.db").read_bytes():
            raise RuntimeError("Database changed during diagnostics")
        result = subprocess.run(command + ["native", base.name, database], cwd=temp,
                                capture_output=True, timeout=60)
        if result.returncode != 1 or json.loads(result.stdout)["valid"] is not False:
            raise RuntimeError("Self-reference was not rejected")


if __name__ == "__main__":
    verify(Path(sys.argv[1]), *sys.argv[2:])
