"""Windows x64 local demo: python scripts/local.py start | stop | db."""
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import tarfile
import time
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / ".runtime"
CACHE = Path(os.environ.get("LOCALAPPDATA", LOCAL)) / "NearbyCoupons" / hashlib.sha256(str(ROOT).encode()).hexdigest()[:12]
PG = CACHE / "pgsql"
DATA = CACHE / "data"
MAVEN = CACHE / "apache-maven-3.9.11" / "bin" / "mvn.cmd"
BASE = "https://repo.maven.apache.org/maven2/"
FILES = {
    "pg.jar": (BASE + "io/zonky/test/postgres/embedded-postgres-binaries-windows-amd64/17.7.0/embedded-postgres-binaries-windows-amd64-17.7.0.jar", "c488d0a4c94b1fcb525e6503c93fc7a0023092ab33762719c7283418f7bddd15"),
    "gis.zip": ("https://download.osgeo.org/postgis/windows/pg17/postgis-bundle-pg17-3.7.0x64.zip", "719f633cb69fc847edb8caed5bf2e90e6c2c5f41dad198272ab9e1f4aadaeb76"),
    "mvn.zip": (BASE + "org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.zip", "0d7125e8c91097b36edb990ea5934e6c68b4440eef4ea96510a0f6815e7eeadb"),
}

def unpack_tools():
    if (CACHE / "ready-v1").exists():
        return
    for name, (url, expected) in FILES.items():
        dest = CACHE / name
        if not dest.exists() or hashlib.sha256(dest.read_bytes()).hexdigest() != expected:
            print("Downloading", name, flush=True)
            urllib.request.urlretrieve(url, dest)
        if hashlib.sha256(dest.read_bytes()).hexdigest() != expected:
            raise RuntimeError(f"Checksum failed for {name}")
    with zipfile.ZipFile(CACHE / "pg.jar") as jar:
        packed = jar.extract(next(name for name in jar.namelist() if name.endswith(".txz")), CACHE)
        with tarfile.open(packed) as archive:
            archive.extractall(PG, filter="data")
    with zipfile.ZipFile(CACHE / "gis.zip") as archive:
        archive.extractall(CACHE / "gis")
    gis = next((CACHE / "gis").iterdir())
    # The spatial bundle's optional curl build depends on external Brotli/HTTP2 DLLs.
    # Retain the self-contained curl shipped with this PostgreSQL distribution.
    shutil.copy2(PG/"bin/libcurl.dll", CACHE/"pg-libcurl.dll")
    for folder in ["bin", "lib", "share", "gdal-data"]:
        shutil.copytree(gis / folder, PG / folder, dirs_exist_ok=True)
    shutil.copy2(CACHE/"pg-libcurl.dll", PG/"bin/libcurl.dll")
    with zipfile.ZipFile(CACHE / "mvn.zip") as archive:
        archive.extractall(CACHE)
    (CACHE / "ready-v1").touch()

def config():
    path = ROOT / ".env"
    if not path.exists():
        try:
            with path.open("x", encoding="ascii") as dest:
                for name in ["DB_PASSWORD", "POSTGRES_PASSWORD", "ADMIN_PASSWORD"]:
                    dest.write(f"{name}={secrets.token_urlsafe(24)}\n")
        except FileExistsError:
            pass
    return dict(line.split("=", 1) for line in path.read_text("utf-8-sig").splitlines() if line and not line.startswith("#"))

def database(env):
    unpack_tools()
    pg_ctl = str(PG / "bin" / "pg_ctl.exe")
    if not (DATA / "PG_VERSION").exists():
        pwfile = CACHE / "initial-password.tmp"
        try:
            pwfile.write_text(env["DB_PASSWORD"], encoding="ascii")
            subprocess.run([str(PG/"bin"/"initdb.exe"), "-D", str(DATA), "-U", "coupons",
                            "-E", "UTF8", "--locale=C", "--auth=scram-sha-256", "--pwfile", str(pwfile)], check=True)
        finally:
            pwfile.unlink(missing_ok=True)
        with (DATA/"postgresql.conf").open("a", encoding="ascii") as cfg:
            cfg.write("\nlisten_addresses = '127.0.0.1'\nport = 55438\n")
    if subprocess.run([pg_ctl, "-D", str(DATA), "status"], stdout=subprocess.DEVNULL).returncode != 0:
        subprocess.run([pg_ctl, "-D", str(DATA), "-l", str(CACHE/"postgres.log"), "-w", "start"], check=True)

def start():
    env = os.environ.copy() | config()
    database(env)
    if sys.argv[1] == "db":
        return
    # Refuse to build over a process already listening on the application port.
    with socket.socket() as probe:
        if probe.connect_ex(("127.0.0.1",18086)) == 0:
            print("Port 18086 already in use. Open http://127.0.0.1:18086 or stop the existing service.")
            return
    subprocess.run(["npm.cmd", "ci", "--cache", str(LOCAL/"npm-cache"), "--no-audit", "--no-fund"], cwd=ROOT/"frontend", check=True)
    subprocess.run(["npm.cmd", "run", "build"], cwd=ROOT/"frontend", check=True)
    subprocess.run([str(MAVEN), "-B", "-ntp", "package"], cwd=ROOT/"backend", check=True)
    env.update(DB_URL="jdbc:postgresql://127.0.0.1:55438/postgres", DB_USER="coupons",
               BIND_ADDRESS="127.0.0.1", PORT="18086", SECURE_COOKIE="false",
               MIGRATION_LOCATIONS="classpath:db/migration,classpath:db/demo")
    with (LOCAL/"server.log").open("wb") as log:
        process = subprocess.Popen(["java", "-jar", str(ROOT/"backend/target/nearby-1.0.0.jar")],
            env=env, stdout=log, stderr=subprocess.STDOUT, stdin=subprocess.DEVNULL,
            creationflags=subprocess.CREATE_NO_WINDOW)
    (LOCAL/"app.pid").write_text(str(process.pid))
    for _ in range(90):
        if process.poll() is not None:
            break
        try:
            with urllib.request.urlopen("http://127.0.0.1:18086/api/me", timeout=1):
                print("Open http://127.0.0.1:18086  |  admin password in .env")
                return
        except OSError:
            time.sleep(1)
    raise RuntimeError("Startup failed. See .runtime/server.log")

def stop():
    pidfile = LOCAL/"app.pid"
    if pidfile.exists():
        pid = int(pidfile.read_text())
        # Validate the PID still belongs to this project's jar before stopping it.
        jar = str(ROOT/"backend/target/nearby-1.0.0.jar").replace("'", "''")
        cmd = (f"$p = Get-CimInstance Win32_Process -Filter 'ProcessId={pid}'; "
               f"if ($p.Name -eq 'java.exe' -and $p.CommandLine.Contains('{jar}')) {{ Stop-Process -Id {pid} }}")
        subprocess.run(["powershell", "-NoProfile", "-Command", cmd], check=True)
        pidfile.unlink()
    if (DATA/"postmaster.pid").exists():
        subprocess.run([str(PG/"bin/pg_ctl.exe"), "-D", str(DATA), "-m", "fast", "-w", "stop"], check=True)

if __name__ == "__main__":
    LOCAL.mkdir(exist_ok=True)
    CACHE.mkdir(parents=True, exist_ok=True)
    if sys.argv[1:] in (["db"], ["start"]):
        start()
    elif sys.argv[1:] == ["stop"]:
        stop()
    elif sys.argv[1:] == ["env"]:
        config()
    else:
        sys.exit("Usage: python scripts/local.py start | stop | db | env")
