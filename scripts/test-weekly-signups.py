#!/usr/bin/env python3
"""Exercise the reporting boundary against synthetic identity data only."""
import datetime as dt
from pathlib import Path
import runpy
import subprocess
import sys
import time

root = Path(__file__).resolve().parents[1]
report = runpy.run_path(str(root / "deploy/public-production/bin/weekly-signups"))
db = subprocess.check_output([
    "docker", "run", "--rm", "-d", "--network=none", "-e", "POSTGRES_HOST_AUTH_METHOD=trust",
    "-e", "POSTGRES_DB=videogame_keycloak", "postgres:18.4-bookworm"], text=True).strip()


def sql(statement):
    return subprocess.check_output([
        "docker", "exec", "-i", "--user", "postgres", db, "psql", "-XqAt", "-d", "videogame_keycloak",
        "-v", "ON_ERROR_STOP=1", "-v", "week=2020-W53", "-v", "start=2020-12-28"],
        input=statement, text=True).strip()


def read(week="2020-W53"):
    return report["measure"](db, week, "2020-W53")


try:
    for _ in range(60):
        if subprocess.run(["docker", "exec", db, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"],
                          stdout=subprocess.DEVNULL).returncode == 0:
            break
        time.sleep(0.5)
    sql("""
        CREATE TABLE realm(id text PRIMARY KEY, name text UNIQUE);
        CREATE TABLE user_entity(id text PRIMARY KEY, realm_id text, service_account_client_link text);
        CREATE TABLE user_attribute(user_id text REFERENCES user_entity ON DELETE CASCADE, name text, value text);
        CREATE INDEX idx_user_attribute_name ON user_attribute(name, value);
        CREATE INDEX idx_user_attribute ON user_attribute(user_id);
    """)
    assert read() == {"status": "unavailable"}
    assert read("2020-W52") == {"status": "before_coverage"}
    assert read((dt.date.today() + dt.timedelta(days=7)).strftime("%G-W%V")) == {"status": "incomplete"}
    sql("""
        INSERT INTO realm VALUES ('product','gameometro'), ('other','master');
        INSERT INTO user_entity VALUES ('operator','product',NULL), ('service','product','client'),
            ('foreign','other',NULL), ('waiting','product',NULL), ('local','product',NULL),
            ('social','product',NULL);
        INSERT INTO user_attribute VALUES ('service','gameometro.firstVerifiedWeek','2020-W53'),
            ('foreign','gameometro.firstVerifiedWeek','2020-W53'),
            ('waiting','gameometro.firstVerifiedWeek','pending'),
            ('operator','unrelated','2020-W53');
    """)
    assert read() == {"status": "ok", "verifiedSignups": 0}
    sql("""
        INSERT INTO user_attribute VALUES ('local','gameometro.firstVerifiedWeek','2020-W53'),
            ('social','gameometro.firstVerifiedWeek','2020-W53');
        UPDATE user_attribute SET value='2021-W01' WHERE user_id='waiting';
    """)
    assert read() == {"status": "ok", "verifiedSignups": 2}
    assert read("2021-W01") == {"status": "ok", "verifiedSignups": 1}
    sql("DELETE FROM user_entity WHERE id='local';")
    assert read() == {"status": "ok", "verifiedSignups": 1}
    sql("""
        INSERT INTO user_entity SELECT i::text,'product',NULL FROM generate_series(1,100000) i;
        INSERT INTO user_attribute SELECT i::text,'gameometro.firstVerifiedWeek','2021-W02'
            FROM generate_series(1,100000) i;
        ANALYZE user_attribute;
        ANALYZE user_entity;
    """)
    assert read("2021-W02") == {"status": "unavailable"}
    if "--explain" in sys.argv:
        print(sql(report["QUERY"].replace("WITH matches", "EXPLAIN (ANALYZE, BUFFERS) WITH matches")))
    sql("INSERT INTO user_attribute VALUES ('social','gameometro.firstVerifiedWeek','2020-W53');")
    assert read() == {"status": "unavailable"}
    print("Weekly signup checks passed.")
finally:
    subprocess.run(["docker", "rm", "-f", db], check=True, stdout=subprocess.DEVNULL)
