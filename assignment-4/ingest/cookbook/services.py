"""The page service and the food service (given code): mocks of two remote services, slow and
unreliable. Each has two ways to call it, as many HTTP client libraries do:

- asynchronous (``parse_page``, ``lookup``): coroutines, awaited on an event loop;
- blocking (``parse_page_blocking``, ``lookup_blocking``): ordinary functions that block the
  calling thread until the answer arrives (or the timeout passes). The sequential ingest uses
  these. Called on a running event loop, they raise ``RuntimeError``: they would stop it.

Both ways reach the same service, with the same rate limit, delays and failures.

Both services:

- Have a rate limit: at most ``rate`` calls start per service second, with bursts of up to one
  second's worth (the bucket is full at the start). A call over the limit raises
  ``RateLimited`` at once; its ``retry_after`` says how many seconds until a call would be
  admitted. Every admitted call uses up one request, whatever its result.
- Take a time scale: it multiplies every delay and the length of a service second. 1 is the real
  setting; 0 removes delays and limits (for development).
- Fail some calls with ``TransientError`` after half the call's delay; the same request made again
  later succeeds. Which calls fail is fixed, counted per page or name.
- Keep their state on the service's side, as a real server does: the rate limit and the count of
  calls per page or name are shared by all calls of a run, from every process of the program.
- Are one per process: create each once, with the settings from the command line.
- Answer only the thread that created them (in a forked process, the first thread that calls).
  A call from any other thread raises ``RuntimeError`` and does not reach the service.
"""
import asyncio
import os
import threading
import time
from dataclasses import dataclass
from typing import Optional

from . import _bundle, _state

FAIL_FRACTION = 0.5


class ServiceError(Exception):
    """Any error of the page or food service."""


class RateLimited(ServiceError):
    """The call is over the rate limit and did not run. Try again after ``retry_after`` seconds."""

    def __init__(self, message: str, retry_after: float):
        super().__init__(message)
        self.retry_after = retry_after


class TransientError(ServiceError):
    """This attempt failed; the same request made again succeeds eventually."""


class UnknownPage(ServiceError):
    """The service has no such page."""


class UnknownFood(ServiceError):
    """The service does not know the name."""


class ServiceInUse(ServiceError):
    """A service of this kind already exists in this process."""


@dataclass(frozen=True)
class Food:
    """The food service's answer for a name: a food, or a redirect to another name.

    A food has ``kashrut`` ("meat", "dairy" or "pareve"), ``group`` (a food group, for example
    "VEGETABLE") and ``allergens`` (a tuple of the FDA's nine major allergens, for example "MILK",
    "TREE_NUTS"), and ``redirect`` None. A redirect has ``redirect`` set to the name to look up
    instead (at most two redirects lead to a food) and the other fields None or empty.
    """
    name: str
    kashrut: Optional[str]
    group: Optional[str]
    allergens: tuple
    redirect: Optional[str]

    @property
    def is_redirect(self) -> bool:
        return self.redirect is not None

    def to_json(self) -> dict:
        return {"kashrut": self.kashrut, "group": self.group, "allergens": list(self.allergens),
                "redirect": self.redirect}

    @staticmethod
    def from_json(name: str, d: dict) -> "Food":
        return Food(name, d["kashrut"], d["group"], tuple(d["allergens"]), d["redirect"])


_instances: dict = {}


def _claim(kind: str, settings: tuple, bundled: bool):
    if not bundled:
        return
    if _instances.get(kind, (None, None))[1] == os.getpid():
        raise ServiceInUse(f"a {kind} already exists in this process (created with {_instances[kind][0]})")
    _instances[kind] = (settings, os.getpid())


class _Owner:
    """The thread a service answers: the one that created it, or in a forked process (where only
    the forking thread survives), the first one that calls."""

    def __init__(self, kind: str):
        self._kind = kind
        self._pid = os.getpid()
        self._thread = threading.get_ident()

    def check(self):
        pid, thread = os.getpid(), threading.get_ident()
        if pid != self._pid:
            self._pid, self._thread = pid, thread
        elif thread != self._thread:
            raise RuntimeError(f"a {self._kind} answers only the thread that created it; "
                               f"this call came from {threading.current_thread().name}")


def _rate_limited(wait: float) -> RateLimited:
    return RateLimited(f"over the rate limit; retry after {wait:.3f} s", wait)


class PageService:
    """The page service: the recipes on a cookbook page, as a vision model on a server would read
    them from the page's image (the service renders the page itself).

    - ``documents()``: the cookbooks the service knows, name -> page count.
    - ``await parse_page(doc, page)``: that page's recipes as a JSON list of recipe objects
      (possibly empty); parse it with ``parse_recipes``. Its delay is fixed per page (about 0.2 to
      2 s at time scale 1).
    """

    def __init__(self, rate: float = 40, time_scale: float = 1.0, *, _data: Optional[dict] = None):
        self._owner = _Owner("PageService")
        _claim("PageService", (rate, time_scale), _data is None)
        data = _data if _data is not None else _bundle.load(_bundle.PAGES)
        if data.get("format") != 1:
            raise ValueError("unsupported bundle format")
        self.rate = rate
        self.time_scale = time_scale
        self._state = (_state.SharedState("page", rate, time_scale) if _data is None
                       else _state.LocalState(rate, time_scale))
        self._pages = {(p["doc"], p["page"]): p for p in data["pages"]}
        docs: dict = {}
        for doc, page in self._pages:
            docs[doc] = max(docs.get(doc, 0), page)
        self._documents = docs

    def __reduce__(self):
        raise TypeError("a PageService cannot be copied or sent to another process")

    def documents(self) -> dict:
        """The cookbooks: name -> number of pages (pages are numbered from 1)."""
        return dict(self._documents)

    async def parse_page(self, doc: str, page: int) -> str:
        """The recipes on a page, as JSON. Raises RateLimited at once (the call did not run),
        TransientError (try again) or UnknownPage."""
        delay, error, result = self._call(doc, page)
        await asyncio.sleep(delay)
        if error is not None:
            raise error
        return result

    def parse_page_blocking(self, doc: str, page: int, timeout: Optional[float] = None) -> str:
        """parse_page as a blocking call. With a timeout (seconds), raises TimeoutError if the
        answer has not arrived by then; the call still counts as made."""
        _not_on_a_loop(self._owner)
        delay, error, result = self._call(doc, page)
        _block(delay, timeout)
        if error is not None:
            raise error
        return result

    def _call(self, doc: str, page: int):
        """Admits one call: (delay, error to raise after the delay or None, result)."""
        self._owner.check()
        wait = self._state.admit()
        if wait is not None:
            raise _rate_limited(wait)
        p = self._pages.get((doc, page))
        if p is None:
            raise UnknownPage(f"no page {page} in {doc!r}")
        attempt = self._state.attempt(f"{doc}\x00{page}")
        delay = p["latency"] * self.time_scale
        if attempt <= p["failures"]:
            return delay * FAIL_FRACTION, TransientError(f"{doc} page {page} failed on attempt {attempt}; try again"), None
        return delay, None, p["recipes"]


class FoodService:
    """The food service: what is known about a canonical ingredient name (``Ingredient.names``),
    as a remote food database would answer.

    - ``await lookup(name)``, or ``lookup_blocking(name, timeout)``: a ``Food``, which is a food or
      a redirect to another name.
    - Its delay is fixed per name: most names take 0.05 to 0.4 s, a few 1 to 2 s.
    - Some calls hang: on its first attempt, a name of a small set never answers (the call waits
      forever). A later call for the same name answers normally.
    - Which names fail and which hang depends on a seed: the environment variable
      ``COOKBOOK_SEED`` (an integer, default 0) when the service is created. Graders use other
      seeds.
    """

    def __init__(self, rate: float = 100, time_scale: float = 1.0, *, _data: Optional[dict] = None,
                 _seed: Optional[int] = None):
        self._owner = _Owner("FoodService")
        _claim("FoodService", (rate, time_scale), _data is None)
        data = _data if _data is not None else _bundle.load(_bundle.FOODS)
        if data.get("format") != 1:
            raise ValueError("unsupported bundle format")
        self.rate = rate
        self.time_scale = time_scale
        self.seed = _seed if _seed is not None else int(os.environ.get("COOKBOOK_SEED", "0"))
        self._state = (_state.SharedState("food", rate, time_scale) if _data is None
                       else _state.LocalState(rate, time_scale))
        self._foods = {f["name"]: Food.from_json(f["name"], f) for f in data["foods"]}

    def __reduce__(self):
        raise TypeError("a FoodService cannot be copied or sent to another process")

    async def lookup(self, name: str) -> Food:
        """What the service knows about one canonical name. Raises RateLimited at once (the call
        did not run), TransientError (try again) or UnknownFood. Some calls never return."""
        delay, error, result = self._call(name)
        if delay is None:
            await asyncio.get_running_loop().create_future()  # never completed
        await asyncio.sleep(delay)
        if error is not None:
            raise error
        return result

    def lookup_blocking(self, name: str, timeout: Optional[float] = None) -> Food:
        """lookup as a blocking call. With a timeout (seconds), raises TimeoutError if the answer
        has not arrived by then; the call still counts as made. Without one, a call that never
        returns blocks forever."""
        _not_on_a_loop(self._owner)
        delay, error, result = self._call(name)
        _block(delay, timeout)
        if error is not None:
            raise error
        return result

    def _call(self, name: str):
        """Admits one call: (delay, or None if it never returns; error to raise or None; result)."""
        self._owner.check()
        wait = self._state.admit()
        if wait is not None:
            raise _rate_limited(wait)
        food = self._foods.get(name)
        if food is None:
            raise UnknownFood(f"no food named {name!r}")
        attempt = self._state.attempt(name)
        delay = latency_seconds(name) * self.time_scale
        if attempt <= failures(name, self.seed):
            return delay * FAIL_FRACTION, TransientError(f"lookup of {name!r} failed on attempt {attempt}; try again"), None
        if attempt == 1 and hangs(name, self.seed):
            return None, None, None
        return delay, None, food


def _not_on_a_loop(owner: "_Owner"):
    """Refuses a blocking call made on a running event loop, before it is admitted."""
    try:
        asyncio.get_running_loop()
    except RuntimeError:
        return
    raise RuntimeError(f"a blocking {owner._kind} call on a running event loop would stop the loop; "
                       "await the coroutine instead")


def _block(delay: Optional[float], timeout: Optional[float]):
    """Blocks for a call's delay (None: forever), or raises TimeoutError after the timeout."""
    if timeout is not None and (delay is None or delay > timeout):
        time.sleep(max(0.0, timeout))
        raise TimeoutError(f"no answer within {timeout:g} s")
    if delay is None:
        while True:
            time.sleep(3600)
    time.sleep(delay)


# Deterministic behaviour per name, the same functions as the Java build's FoodService.

_M64 = (1 << 64) - 1


def _mix(s: str, salt: int) -> int:
    h = (salt ^ 0x9E3779B97F4A7C15) & _M64
    for b in s.encode("utf-8"):
        h ^= b
        h = (h * 0x100000001B3) & _M64
    h ^= h >> 33
    h = (h * 0xFF51AFD7ED558CCD) & _M64
    h ^= h >> 33
    h = (h * 0xC4CEB9FE1A85EC53) & _M64
    return h ^ (h >> 33)


def latency_seconds(name: str) -> float:
    """The name's delay at time scale 1: 0.05 to 0.4 s, or 1 to 2 s for 1 name in 50."""
    h = _mix(name, 0x5EED1A7E5C)
    u = (h >> 11) * 2.0 ** -53
    return 1.0 + u if h % 50 == 0 else 0.05 + 0.35 * u


def failures(name: str, seed: int) -> int:
    """How many first attempts fail: 1 or 2 for 1 name in 20, else 0."""
    h = _mix(name, (seed * 31 + 7) & _M64)
    return 1 + ((h >> 40) & 1) if h % 20 == 0 else 0


def hangs(name: str, seed: int) -> bool:
    """True if the first attempt hangs: 1 name in 50 among those that do not fail."""
    return failures(name, seed) == 0 and _mix(name, (seed * 31 + 11) & _M64) % 50 == 0
