"""Exercise the built application against a dedicated local database."""
import os
import subprocess
import sys
import time
import urllib.request
import psycopg
from psycopg.conninfo import make_conninfo
from local import ROOT, LOCAL, config

def main():
    env = os.environ.copy() | config()
    connection = dict(host="127.0.0.1", port=55438, user="coupons", password=env["DB_PASSWORD"])
    with psycopg.connect(**connection, dbname="postgres", autocommit=True) as db:
        if not db.execute("SELECT 1 FROM pg_database WHERE datname='coupons_test'").fetchone():
            db.execute("CREATE DATABASE coupons_test")
    origin = "http://127.0.0.1:18087"
    env.update(DB_URL="jdbc:postgresql://127.0.0.1:55438/coupons_test",DB_USER="coupons",
               MIGRATION_LOCATIONS="classpath:db/migration,classpath:db/demo",
               PORT="18087", BIND_ADDRESS="127.0.0.1", SECURE_COOKIE="false",
               TEST_URL=origin,TEST_DSN=make_conninfo(**connection,dbname="coupons_test"),
               TEST_ADMIN_PASSWORD=env["ADMIN_PASSWORD"],PYTHONIOENCODING="utf-8")
    with (LOCAL/"test-server.log").open("wb") as log:
        child = subprocess.Popen(["java","-jar",str(ROOT/"backend/target/nearby-1.0.0.jar")],env=env,stdout=log,stderr=log)
        try:
            for _ in range(90):
                if child.poll() is not None:
                    raise RuntimeError("Test service failed. See .runtime/test-server.log")
                try:
                    with urllib.request.urlopen(origin+"/api/me",timeout=1):
                        break
                except OSError:
                    time.sleep(1)
            subprocess.run([sys.executable,"-m","unittest","discover","-s","tests","-v"],env=env,cwd=ROOT,check=True)
            if "--browser" in sys.argv:
                subprocess.run([sys.executable,"tests/browser_flow.py"],env=env,cwd=ROOT,check=True)
        finally:
            child.terminate()
            child.wait(timeout=20)

if __name__ == "__main__":
    main()
