"""A service's state (internal): its rate limit (a token bucket in service seconds) and how many
calls it has received for each page or name.

The state belongs to the service, not to the process calling it, as on a real server: every
process of one program that uses the service shares one state. The first process to create the
service makes the state (an SQLite file in the temporary directory) and passes its path to the
processes it starts in an environment variable; it removes the file when it exits.
"""
import atexit
import multiprocessing
import os
import sqlite3
import tempfile
import threading
import time
from typing import Optional


class LocalState:
    """State held in this process only (the unit tests' made-up services)."""

    def __init__(self, rate: float, time_scale: float):
        self._bucket = _Bucket(rate, time_scale)
        self._tokens, self._at = self._bucket.initial()
        self._attempts: dict = {}
        self._lock = threading.Lock()

    def admit(self) -> Optional[float]:
        """None if a call may start now (and uses up one request), else seconds to wait."""
        with self._lock:
            self._tokens, self._at, wait = self._bucket.take(self._tokens, self._at)
            return wait

    def attempt(self, key: str) -> int:
        """Counts one more call for the page or name; returns its number, from 1."""
        with self._lock:
            n = self._attempts[key] = self._attempts.get(key, 0) + 1
            return n


class SharedState:
    """State shared by every process of the program (the bundled services)."""

    def __init__(self, kind: str, rate: float, time_scale: float):
        self._bucket = _Bucket(rate, time_scale)
        self._lock = threading.Lock()
        var = f"COOKBOOK_{kind.upper()}_STATE"
        path = os.environ.get(var)
        if path is None:
            if multiprocessing.parent_process() is not None:
                raise RuntimeError(f"this process cannot reach the {kind} service: it was started "
                                   f"before the program's first {kind} service was created")
            _sweep()
            fd, path = tempfile.mkstemp(prefix=f"cookbook-{kind.lower()}-{os.getpid()}-", suffix=".db")
            os.close(fd)
            os.environ[var] = path
            self._path = path
            with self._connect() as db:
                db.executescript("""
                    CREATE TABLE settings (rate REAL, time_scale REAL);
                    CREATE TABLE bucket (tokens REAL, at REAL);
                    CREATE TABLE attempts (key TEXT PRIMARY KEY, n INTEGER);""")
                db.execute("INSERT INTO settings VALUES (?, ?)", (rate, time_scale))
                db.execute("INSERT INTO bucket VALUES (?, ?)", self._bucket.initial())
            atexit.register(_remove, path, os.getpid())
        else:
            self._path = path
            with self._connect() as db:
                settings = db.execute("SELECT rate, time_scale FROM settings").fetchone()
            if settings != (rate, time_scale):
                raise ValueError(f"the {kind} service already runs with rate {settings[0]:g} and "
                                 f"time scale {settings[1]:g} in this program")
        self._db = None
        self._pid = None

    def admit(self) -> Optional[float]:
        if self._bucket.unlimited:
            return None
        with self._transaction() as db:
            tokens, at, wait = self._bucket.take(*db.execute("SELECT tokens, at FROM bucket").fetchone())
            db.execute("UPDATE bucket SET tokens = ?, at = ?", (tokens, at))
            return wait

    def attempt(self, key: str) -> int:
        with self._transaction() as db:
            db.execute("INSERT INTO attempts VALUES (?, 1) ON CONFLICT (key) DO UPDATE SET n = n + 1", (key,))
            return db.execute("SELECT n FROM attempts WHERE key = ?", (key,)).fetchone()[0]

    def _connect(self):
        db = sqlite3.connect(self._path, timeout=60, isolation_level=None, check_same_thread=False)
        db.execute("PRAGMA journal_mode = WAL")
        db.execute("PRAGMA synchronous = OFF")
        return _Closing(db)

    def _transaction(self):
        return _Transaction(self)

    def _connection(self) -> sqlite3.Connection:
        if self._pid != os.getpid():  # first use, or a copy of this object in a forked process
            self._db = self._connect().db
            self._pid = os.getpid()
        return self._db


class _Bucket:
    """The token bucket's arithmetic: rate requests per service second, bursts of one second's worth."""

    def __init__(self, rate: float, time_scale: float):
        if not rate > 0 or rate == float("inf"):
            raise ValueError("rate must be positive")
        if time_scale < 0:
            raise ValueError("time_scale must not be negative")
        self.rate = rate
        self.burst = max(1.0, rate)
        self.refill = 0.0 if time_scale == 0 else rate / time_scale  # requests per real second
        self.unlimited = self.refill == 0

    def initial(self) -> tuple:
        return self.burst, time.monotonic()

    def take(self, tokens: float, at: float) -> tuple:
        """(tokens, at, None) if a request is admitted, else (tokens, at, seconds to wait)."""
        if self.unlimited:
            return tokens, at, None
        now = time.monotonic()
        tokens = min(self.burst, tokens + (now - at) * self.refill)
        if tokens >= 1:
            return tokens - 1, now, None
        return tokens, now, (1 - tokens) / self.refill


class _Closing:
    def __init__(self, db):
        self.db = db

    def __enter__(self):
        return self.db

    def __exit__(self, *exc):
        self.db.close()


class _Transaction:
    def __init__(self, state: SharedState):
        self.state = state

    def __enter__(self):
        self.state._lock.acquire()
        try:
            self.db = self.state._connection()
            self.db.execute("BEGIN IMMEDIATE")
        except BaseException:
            self.state._lock.release()
            raise
        return self.db

    def __exit__(self, exc_type, *exc):
        try:
            self.db.execute("ROLLBACK" if exc_type else "COMMIT")
        finally:
            self.state._lock.release()


def _sweep():
    """Removes state files left by programs that were killed (their exit handler never ran)."""
    import glob
    for path in glob.glob(os.path.join(tempfile.gettempdir(), "cookbook-*-*-*.db")):
        try:
            owner = int(os.path.basename(path).split("-")[2])
        except ValueError:
            continue
        if owner != os.getpid() and not _alive(owner):
            _remove(path, os.getpid())


def _alive(pid: int) -> bool:
    if os.name == "nt":
        return True  # no cheap check on Windows; leave the file
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    return True


def _remove(path: str, owner: int):
    if os.getpid() != owner:
        return
    for p in (path, path + "-wal", path + "-shm"):
        try:
            os.remove(p)
        except OSError:
            pass
