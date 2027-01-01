"""Stage 6.1: check writer exclusion, rollback and late deltas with the compiled BucketSql."""

import re
import sqlite3
import subprocess
import tempfile
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from pathlib import Path
from threading import Event


def compiled_statements():
    build = Path(__file__).resolve().parents[2] / "app/build"
    classes = build / "intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"
    output = subprocess.check_output(
        ["javap", "-constants", "-classpath", str(classes), "com.o2z.subidash.light.data.BucketSql"],
        text=True,
    )
    return dict(re.findall(r'String (\w+) = "([^"]+)";', output))


def audit(path, sql):
    start = 1_800_000_000_000
    step = 600_000
    bounds = (start, start + 20 * step)
    late = start + 6 * step
    totals = "SELECT count(*), sum(fuel), sum(km) FROM buckets"

    def writer(blocked, resume):
        with closing(sqlite3.connect(path, timeout=0, isolation_level=None)) as other:
            try:
                other.execute(sql["ADD"], (late, 0.5, 4))
            except sqlite3.OperationalError as error:
                if error.sqlite_errorcode != sqlite3.SQLITE_BUSY:
                    raise
            else:
                raise AssertionError("second writer entered an uncommitted merge")
            view = other.execute(totals).fetchone()
            blocked.set()
            if not resume.wait(10):
                raise TimeoutError("maintenance did not finish")
            for time in (late, late + 10_000):
                other.execute(sql["ADD"], (time, 0.5, 4))
            return view

    with closing(sqlite3.connect(path, isolation_level=None)) as db, ThreadPoolExecutor(1) as pool:
        db.executescript("""
            CREATE TABLE buckets(time INTEGER PRIMARY KEY, fuel REAL, km REAL);
            CREATE TABLE volts(time INTEGER PRIMARY KEY, v REAL);
        """)
        db.execute("BEGIN")
        db.executemany(sql["ADD"], ((start + 10_000 * i, 0.125, 1.5) for i in range(-1, 1201)))
        db.execute("INSERT INTO volts VALUES (?,12)", (start - 10_000,))
        db.commit()

        def merge():
            db.execute("BEGIN IMMEDIATE")
            db.execute("DELETE FROM buckets WHERE time<?", (start,))
            db.execute("DELETE FROM volts WHERE time<?", (start,))
            db.execute(sql["COMPACT"], bounds)

        for commit in (False, True):
            blocked, resume = Event(), Event()
            before = db.execute(totals).fetchone()
            merge()
            task = pool.submit(writer, blocked, resume)
            try:
                if not blocked.wait(10):
                    task.result(timeout=1)
                    raise TimeoutError("second connection did not observe the lock")
                db.execute(sql["DELETE_DETAILS"], bounds)
                if commit:
                    db.commit()
                else:
                    db.rollback()
            finally:
                resume.set()
            assert task.result(timeout=10) == before
            assert db.execute("SELECT count(*) FROM volts").fetchone()[0] == int(not commit)
            print("commit" if commit else "rollback", before, "->", db.execute(totals).fetchone())

        merge()
        db.execute(sql["DELETE_DETAILS"], bounds)
        db.commit()
        result = db.execute(totals).fetchone()
        assert result == (21, 152.125, 1817.5), result
        assert db.execute("SELECT fuel,km FROM buckets WHERE time=?", (late,)).fetchone() == (9.5, 106.0)
        assert db.execute("PRAGMA integrity_check").fetchall() == [("ok",)]
        print("SQLite", sqlite3.sqlite_version, "final:", result, "integrity_check: ok")


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Run without -O: checks use assert.")
    with tempfile.TemporaryDirectory(prefix="subidash-audit-") as folder:
        audit(Path(folder) / "events.db", compiled_statements())
