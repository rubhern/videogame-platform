#!/usr/bin/env python3
"""Exercise the owner command against two isolated databases on disposable PostgreSQL."""
import datetime as dt
from pathlib import Path
import runpy
import subprocess
import time
import uuid
from zoneinfo import ZoneInfo

ROOT = Path(__file__).resolve().parents[1]
report = runpy.run_path(str(ROOT / "deploy/public-production/bin/weekly-activation"))
boundaries = report["boundaries"]
for label, hours in [("2026-W13", 167), ("2026-W43", 169), ("2026-W53", 168)]:
    a, b = boundaries(label)
    assert b - a == hours * 3600

container = subprocess.check_output([
    "docker", "run", "--rm", "-d", "--network=none",
    "-e", "POSTGRES_HOST_AUTH_METHOD=trust", "postgres:18.4-bookworm"], text=True).strip()


def sql(db, query):
    return report["sql"](container, db, query)


def product(query):
    return sql("videogame_platform", query)


def identity(query):
    return sql("videogame_keycloak", query)


def check():
    sql("postgres", "CREATE ROLE videogame_app; CREATE DATABASE videogame_platform; CREATE DATABASE videogame_keycloak;")
    product("CREATE SCHEMA ratings; CREATE TABLE ratings.rating(user_id uuid, created_at timestamptz NOT NULL, game_id uuid DEFAULT gen_random_uuid());")
    migration = ROOT / "backend/src/main/resources/db/migration/V20261227_103000__record_weekly_rating_activation.sql"
    product(migration.read_text())
    identity("""
        CREATE TABLE realm(id text PRIMARY KEY, name text UNIQUE);
        CREATE TABLE user_entity(id text PRIMARY KEY, realm_id text, created_timestamp bigint,
                                 service_account_client_link text);
        INSERT INTO realm VALUES ('product','gameometro'), ('other','master');
    """)
    today = dt.datetime.now(ZoneInfo("Europe/Madrid")).date()
    # The Monday three weeks ago can be expired on Sunday. Pick the latest mature cohort.
    monday = today - dt.timedelta(days=today.weekday() + 14)
    if boundaries(monday.strftime("%G-W%V"))[1] + 168 * 3600 > time.time():
        monday -= dt.timedelta(days=7)
    week = monday.strftime("%G-W%V")
    start, end = boundaries(week)

    def read(label=week):
        return report["measure"](container, label)

    assert read() == {"status": "before_coverage"}
    product("UPDATE ratings.activation_coverage SET started_at = now() - interval '100 days';")
    assert read(today.strftime("%G-W%V")) == {"status": "immature"}
    assert read((today - dt.timedelta(days=35)).strftime("%G-W%V")) == {"status": "expired"}
    assert read() == {"status": "ok", "activated": 0}

    def account(created, realm="product", service="NULL"):
        subject = str(uuid.uuid4())
        identity(f"INSERT INTO user_entity VALUES ('{subject}', '{realm}', {created}, {service});")
        return report["privacy"]["derive_user_id"](report["ISSUER"], subject)

    def insert(user, millis):
        return f"INSERT INTO ratings.rating VALUES ('{user}',to_timestamp({millis}/1000.0));"

    created = start * 1000
    cutoff = created + 168 * 3600 * 1000
    user = account(created)
    product(insert(account(created), cutoff) + insert(account(created, service="'client'"), created)
            + insert(account(created, realm="other"), created) + insert(account(end * 1000), end * 1000)
            + "BEGIN;" + insert(user, created) + "ROLLBACK;")
    assert read() == {"status": "ok", "activated": 0}
    product(insert(user, cutoff - 1))
    assert read() == {"status": "ok", "activated": 1}
    product(insert(user, created) + insert(user, created + 1)
            + "DELETE FROM ratings.rating;")
    assert read() == {"status": "ok", "activated": 1}
    runtime = report["privacy"]["Runtime"]
    target = object.__new__(runtime)
    target.postgres_container = container
    assert target.activation_times(user)
    assert target.delete_ratings(user) == 0
    assert not target.activation_times(user)
    assert read() == {"status": "ok", "activated": 0}
    late = account(end * 1000 - 1)
    product(insert(late, end * 1000 + 1))
    assert read() == {"status": "ok", "activated": 1}
    product("""INSERT INTO ratings.rating SELECT gen_random_uuid(), now() - interval '30 days'
               FROM generate_series(1,5001); SELECT ratings.prune_weekly_first_ratings();""")
    old = "SELECT count(*) FROM ratings.weekly_first_rating WHERE first_at < now() - interval '28 days';"
    assert product(old) == "1"
    product("SELECT ratings.prune_weekly_first_ratings();")
    assert product(old) == "0"
    assert read() == {"status": "ok", "activated": 1}
    identity(f"""INSERT INTO user_entity
               SELECT gen_random_uuid()::text, 'product', {created}, NULL
               FROM generate_series(1, {report["LIMIT"]});""")
    assert read() == {"status": "unavailable"}
    identity("TRUNCATE user_entity; INSERT INTO user_entity VALUES (gen_random_uuid()::text,'product',NULL,NULL);")
    assert read() == {"status": "unavailable"}


try:
    for _ in range(60):
        if subprocess.run(["docker", "exec", container, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"],
                          stdout=subprocess.DEVNULL).returncode == 0:
            break
        time.sleep(0.5)
    check()
    print("Weekly activation checks passed.")
finally:
    subprocess.run(["docker", "rm", "-f", container], check=True, stdout=subprocess.DEVNULL)
