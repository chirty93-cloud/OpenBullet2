"""Exercise the packaged CLI on disposable EF Core fixtures from the CI matrix."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile


def verify(fixtures, language, country, timezone):
    target = Path(__file__).resolve().parents[1] / "openbullet-migration" / "target"
    jar, = target.glob("openbullet-migration-*.jar")
    command = ["java", f"-Duser.language={language}", f"-Duser.country={country}",
               f"-Duser.timezone={timezone}", "-jar", str(jar)]
    success = {"status": "passed", "tablesChecked": 7, "invalidIds": 0, "foreignKeyViolations": 0}
    with tempfile.TemporaryDirectory() as temp:
        # Run outside the checkout so no command can rely on local project files.
        version = subprocess.check_output([*command, "--version"], cwd=temp, timeout=30, text=True)
        if version.strip() != "OpenBullet Migration " + jar.stem.removeprefix("openbullet-migration-"):
            raise RuntimeError("Incorrect packaged CLI version")
        license_text = subprocess.check_output([*command, "--license"], cwd=temp, timeout=30, encoding="utf-8")
        if license_text != (target.parents[2] / "LICENSE").read_text(encoding="utf-8"):
            raise RuntimeError("Packaged license differs from the repository")
        (Path(temp) / "CHANGELOG.md").write_text("shadow", encoding="utf-8")
        notes = subprocess.check_output([*command, "changelog"], cwd=temp, timeout=30, encoding="utf-8")
        if notes != (target.parents[2] / "CHANGELOG.md").read_text(encoding="utf-8"):
            raise RuntimeError("Packaged changelog differs from the repository")
        changes = subprocess.check_output([*command, "changelog", "--between", "0.2.5", "0.3.1"],
                                          cwd=temp, timeout=30, encoding="utf-8")
        expected = notes[notes.index("## 0.3.1 ("):notes.index("## 0.2.5 (")]
        if changes.rstrip() != expected.rstrip():
            raise RuntimeError("Packaged release comparison differs from the changelog")
        for extension in ("md", "html", "pdf"):
            path = Path(temp) / f"Porównanie wydań.{extension}"
            # Windows java.exe may translate arguments through the system code page.
            destination = path.as_uri() if sys.platform == "win32" else str(path)
            exported = subprocess.run([*command, "changelog", "--between", "0.2.5", "0.3.1",
                                       "--export", destination], cwd=temp, capture_output=True, timeout=30)
            if exported.returncode or not path.is_file():
                raise RuntimeError(f"{extension} export failed with code {exported.returncode}")
            if extension == "md" and path.read_text(encoding="utf-8").rstrip() != expected.rstrip():
                raise RuntimeError("Incorrect Markdown comparison")
            if extension == "html" and path.read_text(encoding="utf-8").count("<section>") != 2:
                raise RuntimeError("Incorrect HTML comparison")
            if extension == "pdf" and not path.read_bytes().startswith(b"%PDF-"):
                raise RuntimeError("Missing PDF comparison")
        relative = subprocess.run([*command, "changelog", "--between", "0.2.5", "0.3.1",
                                   "--export", "release notes.md"], cwd=temp, timeout=30)
        if relative.returncode or not (Path(temp) / "release notes.md").is_file():
            raise RuntimeError(f"Relative export failed with code {relative.returncode}")
        # Exercise the missing-resource path using an isolated copy of the metadata library.
        library, = (target / "lib").glob("openbullet-app-info-*.jar")
        shutil.copytree(target / "lib", Path(temp) / "lib", ignore=shutil.ignore_patterns(library.name))
        shutil.copyfile(jar, Path(temp) / jar.name)
        with ZipFile(library) as original, ZipFile(Path(temp) / "lib" / library.name, "w") as stripped:
            for name in original.namelist():
                if not name.endswith("/CHANGELOG.md"):
                    stripped.writestr(name, original.read(name))
        missing = subprocess.run([*command[:-1], jar.name, "changelog"], cwd=temp, timeout=30,
                                 capture_output=True, encoding="utf-8")
        if missing.returncode != 1 or missing.stdout or "Cannot read bundled release notes." not in missing.stderr:
            raise RuntimeError("Unexpected CLI response to a missing changelog")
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
            output = Path(temp) / f"{host}.html"
            result = subprocess.run(command + ["report", host, base.name, reference, "--history", host,
                                               "--export", output.name], cwd=temp, capture_output=True, timeout=60)
            if result.returncode:
                raise RuntimeError(f"{host} exited with code {result.returncode}")
            html = output.read_text(encoding="utf-8")
            if html.count("Tables checked: 7") != 2 or data.name in html or str(reference) in html:
                raise RuntimeError("Unexpected aggregate report contents")
            expected = {"command": "report", "host": host.upper(), "valid": True,
                        "config": {"status": "passed"}, "diagnose": success, "integrity": success}
            if json.loads(result.stdout) != expected or b"READY" not in result.stderr:
                raise RuntimeError(f"Unexpected {host} report or diagnostic stream")
            (target / f"report-{host}.json").write_bytes(result.stdout)
        history = subprocess.run(command + ["history", "native"], cwd=temp, capture_output=True, timeout=60)
        if history.returncode or json.loads(history.stdout)["reports"][0]["trend"] != "baseline":
            raise RuntimeError("Missing initial history measurement")
        comparison = subprocess.run(command + ["compare", target / "report-native.json",
                                               Path("native") / "report-0000000001.json"],
                                    cwd=temp, capture_output=True, timeout=60)
        if comparison.returncode or json.loads(comparison.stdout)["trend"] != "unchanged":
            raise RuntimeError("Archived measurement differs from stdout")
        rotation = subprocess.run(command + ["report", "native", base.name, reference,
                                              "--history", "native", "--keep", "1"],
                                  cwd=temp, capture_output=True, timeout=60)
        archive = Path(temp) / "native"
        if rotation.returncode or (archive / "report-0000000001.json").exists():
            raise RuntimeError("Retention limit was not applied")
        check = command + ["verify-history", "native"]
        verified = subprocess.run(check, cwd=temp, capture_output=True, timeout=60)
        if verified.returncode or json.loads(verified.stdout)["reportsVerified"] != 1:
            raise RuntimeError("Rotated history failed verification")
        with (archive / "report-0000000002.json").open("ab") as report:
            report.write(b" ")
        damaged = subprocess.run(check, cwd=temp, capture_output=True, timeout=60)
        if damaged.returncode != 1 or json.loads(damaged.stdout)["valid"] is not False:
            raise RuntimeError("Modified report passed verification")
        if database.read_bytes() != (fixtures / "source.db").read_bytes():
            raise RuntimeError("Database changed during diagnostics")
        # Exercise self-reference without passing the configured filename through the launcher.
        reference = base / "reference.db"
        reference.hardlink_to(database)
        result = subprocess.run(command + ["report", "native", base.name, reference], cwd=temp,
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
