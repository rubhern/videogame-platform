#!/usr/bin/env python3
"""Exercise the actual monthly SQL and operator reading on disposable PostgreSQL."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import runpy
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
report = runpy.run_path(str(ROOT / "deploy/public-production/bin/monthly-return"))
measure = report["measure"]
container = subprocess.check_output([
    "docker", "run", "--rm", "-d", "--network=none", "-e", "POSTGRES_HOST_AUTH_METHOD=trust",
    "-e", "POSTGRES_DB=videogame_platform", "postgres:18.4-bookworm"], text=True).strip()


def sql(statement):
    return subprocess.check_output([
        "docker", "exec", "-i", container, "psql", "-U", "postgres", "-XqAt",
        "-v", "ON_ERROR_STOP=1", "-d", "videogame_platform", "-f", "-"],
        input=statement, text=True, timeout=30).strip()


def read(day="2027-02-01", first="2027-01"):
    # Pin only the disposable database clock. Production has no clock override.
    measure.__globals__["QUERY"] = report["QUERY"].replace("current_date", f"date '{day}'")
    return measure(container, "2027-01", first)


def check():
    sql("""
        CREATE ROLE videogame_app;
        CREATE SCHEMA catalogue;
        CREATE TABLE catalogue.game_library_entry(user_id uuid, state text, position_key numeric, notice date);
        GRANT USAGE ON SCHEMA catalogue TO videogame_app;
        GRANT ALL ON catalogue.game_library_entry TO videogame_app;
        ALTER DEFAULT PRIVILEGES IN SCHEMA catalogue GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO videogame_app;
    """)
    migration = ROOT / "backend/src/main/resources/db/migration/V20261228_120000__measure_monthly_return.sql"
    sql(migration.read_text().replace("statement_timestamp()", "current_setting('fixture.clock')::timestamptz"))
    sql("UPDATE catalogue.return_coverage SET started_at = '2027-01-01 00:01+01'")
    assert read()["status"] == "before_coverage"
    sql("UPDATE catalogue.return_coverage SET started_at = '2027-01-01 00:00+01'")
    assert read(first="2027-02")["status"] == "before_coverage"
    assert read("2027-01-31")["status"] == "incomplete"
    assert read("2027-02-07")["status"] == "expired"
    assert read() == {"status": "ok", "returningPlayers": 0}
    player = "11111111-1111-4111-8111-111111111111"

    def act(instant, command):
        return sql(f"SET ROLE videogame_app; SET fixture.clock = '{instant}+00'; " + command)

    activity = f"SELECT catalogue.record_monthly_activity('{player}')"
    act("2026-12-31 22:59", activity)
    act("2026-12-31 23:00", f"INSERT INTO catalogue.game_library_entry VALUES ('{player}', 'wished', 1)")
    act("2027-01-03 22:59", activity)
    assert sql("SELECT first_week FROM catalogue.monthly_return ORDER BY month_start") == "2026-12-28\n2026-12-28"
    act("2027-01-03 23:00", """
        UPDATE catalogue.game_library_entry SET state=state, notice=current_date;
        BEGIN; DELETE FROM catalogue.game_library_entry; ROLLBACK;
    """)
    assert read()["returningPlayers"] == 0
    act("2027-01-03 23:00", "UPDATE catalogue.game_library_entry SET position_key = 2")
    act("2027-01-13 12:00", activity)
    assert read("2027-02-06") == {"status": "ok", "returningPlayers": 1}
    assert sql("SELECT first_week IS NULL FROM catalogue.monthly_return WHERE month_start='2027-01-01'") == "t"
    sql("TRUNCATE catalogue.monthly_return")
    act("2027-01-10 12:00", "UPDATE catalogue.game_library_entry SET state = 'playing'")
    act("2027-01-11 12:00", "DELETE FROM catalogue.game_library_entry")
    assert read()["returningPlayers"] == 1
    sql(f"INSERT INTO catalogue.game_library_entry VALUES ('{player}', 'wished', 1); DELETE FROM catalogue.monthly_return; DELETE FROM catalogue.game_library_entry")
    assert sql("SELECT count(*) FROM catalogue.monthly_return") == "0"
    # Spring-forward Sunday has a 22:00 UTC Monday boundary. Concurrent writers
    # must converge on one return marker regardless of which statement wins.
    with ThreadPoolExecutor(max_workers=2) as pool:
        list(pool.map(lambda instant: act(instant, activity),
                      ["2027-03-28 21:59", "2027-03-28 22:00"]))
    assert sql("SELECT first_week IS NULL FROM catalogue.monthly_return") == "t"
    # Both occurrences of 02:30 on fall-back Sunday belong to the same week.
    act("2027-10-31 00:30", activity)
    act("2027-10-31 01:30", activity)
    assert sql("SELECT first_week FROM catalogue.monthly_return WHERE month_start='2027-10-01'") == "2027-10-25"
    sql("TRUNCATE catalogue.monthly_return")
    sql("""INSERT INTO catalogue.monthly_return
           SELECT gen_random_uuid(), '2027-01-01', '2027-01-04' FROM generate_series(1,100000);
           INSERT INTO catalogue.monthly_return VALUES (gen_random_uuid(),'2027-01-01',NULL);
           ANALYZE catalogue.monthly_return;""")
    query = measure.__globals__["QUERY"].replace(":'start'", "'2027-01-01'")
    plan = sql(query.replace("WITH bounds", "EXPLAIN (ANALYZE, BUFFERS) WITH bounds"))
    assert "monthly_return_totals" in plan, plan
    sql("""INSERT INTO catalogue.monthly_return
           SELECT gen_random_uuid(), '2027-01-01', NULL FROM generate_series(1,50000)""")
    assert read() == {"status": "unavailable"}
    act("2027-02-06 22:59", "SELECT catalogue.prune_monthly_return()")
    assert sql("SELECT count(*) FROM catalogue.monthly_return") == "150001"
    act("2027-02-06 23:00", "SELECT catalogue.prune_monthly_return()")
    assert sql("SELECT count(*) FROM catalogue.monthly_return") == "145001"


try:
    for _ in range(60):
        if subprocess.run(["docker", "exec", container, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"],
                          stdout=subprocess.DEVNULL).returncode == 0:
            break
        time.sleep(0.5)
    check()
    print("Monthly return checks passed.")
finally:
    subprocess.run(["docker", "rm", "-f", container], check=True, stdout=subprocess.DEVNULL)
