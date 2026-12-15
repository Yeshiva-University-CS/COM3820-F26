"""Tests of the given module on made-up data (no cookbook text). Run from the ingest folder:
uv run python -m unittest discover -s tests -v"""
import asyncio
import json
import pathlib
import pickle
import tempfile
import time
import unittest

from cookbook import (Food, FoodService, PageService, RateLimited, ServiceInUse, TransientError,
                      UnknownFood, UnknownPage, handoff, parse_recipes, peak_memory)
from cookbook import _bundle, services


def recipe(doc, page, title):
    return {"id": f"{doc}/page-{page:03d}#1", "pdf": doc, "page": page, "section": "Fish", "title": title,
            "source": None, "servings": None, "times": None,
            "ingredients": [{"text": "2 eggs", "quantity": "2", "unit": None, "item": "eggs", "note": None,
                             "group": None}],
            "steps": ["Beat."], "notes": [], "tags": [], "continuation": None}


def pages_data(latency=0.0, failures=None):
    failures = failures or {}
    return {"format": 1, "pages": [
        {"doc": d, "page": p, "latency": latency, "failures": failures.get((d, p), 0),
         "recipes": json.dumps([recipe(d, p, f"{d} {p}")])}
        for d, n in (("book1", 3), ("book2", 2)) for p in range(1, n + 1)]}


def first(pred):
    return next(f"food {i}" for i in range(100_000) if pred(f"food {i}"))


PLAIN = first(lambda n: services.failures(n, 0) == 0 and not services.hangs(n, 0) and services.latency_seconds(n) < 0.5)
FAILS_TWICE = first(lambda n: services.failures(n, 0) == 2)
HANGS = first(lambda n: services.hangs(n, 0))


def foods_data():
    fs = [{"name": n, "kashrut": "dairy", "group": "DAIRY", "allergens": ["MILK"], "redirect": None}
          for n in (PLAIN, FAILS_TWICE, HANGS)]
    fs.append({"name": "alias", "kashrut": None, "group": None, "allergens": [], "redirect": PLAIN})
    return {"format": 1, "foods": fs}


def run(coro):
    return asyncio.run(coro)


class PageServiceTest(unittest.TestCase):
    def test_documents_and_pages(self):
        s = PageService(10, 0, _data=pages_data())
        self.assertEqual({"book1": 3, "book2": 2}, s.documents())
        rs = parse_recipes(run(s.parse_page("book2", 2)))
        self.assertEqual("book2 2", rs[0].title)
        self.assertEqual(("egg",), rs[0].ingredients[0].names)
        with self.assertRaises(UnknownPage):
            run(s.parse_page("book2", 3))

    def test_transient_failures_then_success(self):
        s = PageService(10, 0, _data=pages_data(failures={("book1", 2): 2}))
        for _ in range(2):
            with self.assertRaises(TransientError):
                run(s.parse_page("book1", 2))
        self.assertEqual("book1 2", parse_recipes(run(s.parse_page("book1", 2)))[0].title)

    def test_calls_overlap(self):
        s = PageService(100, 1.0, _data=pages_data(latency=0.3))

        async def five():
            return await asyncio.gather(*(s.parse_page("book1", 1 + k % 3) for k in range(5)))

        t0 = time.monotonic()
        run(five())
        self.assertLess(time.monotonic() - t0, 0.6)

    def test_rate_limit(self):
        s = PageService(4, 1.0, _data=pages_data())

        async def go():
            for _ in range(4):
                await s.parse_page("book1", 1)
            with self.assertRaises(RateLimited) as e:
                await s.parse_page("book1", 1)
            self.assertTrue(0.15 < e.exception.retry_after <= 0.25, e.exception.retry_after)
            await asyncio.sleep(e.exception.retry_after)
            await s.parse_page("book1", 1)

        run(go())


class FoodServiceTest(unittest.TestCase):
    def test_foods_and_redirects(self):
        s = FoodService(10, 0, _data=foods_data(), _seed=0)
        f = run(s.lookup(PLAIN))
        self.assertEqual(Food(PLAIN, "dairy", "DAIRY", ("MILK",), None), f)
        self.assertFalse(f.is_redirect)
        a = run(s.lookup("alias"))
        self.assertTrue(a.is_redirect)
        self.assertEqual(PLAIN, a.redirect)
        with self.assertRaises(UnknownFood):
            run(s.lookup("no such food"))

    def test_transient_failures_then_success(self):
        s = FoodService(10, 0, _data=foods_data(), _seed=0)
        for _ in range(2):
            with self.assertRaises(TransientError):
                run(s.lookup(FAILS_TWICE))
        self.assertEqual(FAILS_TWICE, run(s.lookup(FAILS_TWICE)).name)

    def test_first_attempt_of_a_hanging_name_never_returns(self):
        s = FoodService(10, 0, _data=foods_data(), _seed=0)

        async def go():
            with self.assertRaises(TimeoutError):
                async with asyncio.timeout(0.3):
                    await s.lookup(HANGS)
            self.assertEqual(HANGS, (await s.lookup(HANGS)).name)

        run(go())

    def test_latency(self):
        s = FoodService(100, 1.0, _data=foods_data(), _seed=0)
        t0 = time.monotonic()
        run(s.lookup(PLAIN))
        self.assertGreaterEqual(time.monotonic() - t0, services.latency_seconds(PLAIN) * 0.95)

    def test_deterministic_and_seeded(self):
        names = [f"name {i}" for i in range(20_000)]
        fail0 = sum(services.failures(n, 0) > 0 for n in names)
        hang0 = [n for n in names if services.hangs(n, 0)]
        slow = sum(services.latency_seconds(n) >= 1.0 for n in names)
        self.assertTrue(800 < fail0 < 1200, fail0)
        self.assertTrue(300 < len(hang0) < 460, len(hang0))
        self.assertTrue(300 < slow < 500, slow)
        self.assertNotEqual(hang0, [n for n in names if services.hangs(n, 1)])

    def test_same_functions_as_java(self):
        # Values from the Java build's FoodService (2026-12-14), so both languages agree.
        self.assertEqual(0.34666142521148485, services.latency_seconds("salt"))
        self.assertEqual(0.267494123912179, services.latency_seconds("\u00e9clair"))
        self.assertEqual((0, 1, 0), tuple(services.failures("unsalted butter", s) for s in (0, 5, -3)))
        self.assertEqual((0, 2, 0), tuple(services.failures("chicken broth", s) for s in (0, 5, -3)))
        self.assertEqual(1037, sum(services.failures(f"name {i}", 0) > 0 for i in range(20_000)))
        self.assertEqual(391, sum(services.hangs(f"name {i}", 7) for i in range(20_000)))


class BundledServicesTest(unittest.TestCase):
    def test_one_per_process_and_not_copyable(self):
        s = PageService(1000, 0)
        with self.assertRaises(ServiceInUse):
            PageService(1000, 0)
        with self.assertRaises(TypeError):
            pickle.dumps(s)
        f = FoodService(1000, 0)
        self.assertEqual("pareve", run(f.lookup("salt")).kashrut)
        self.assertTrue(run(f.lookup("potao")).is_redirect)
        self.assertEqual({"cookbook1", "cookbook2"}, set(s.documents()))

    def test_bundles_are_encoded(self):
        for name in (_bundle.PAGES, _bundle.FOODS):
            raw = (_bundle.DATA / name).read_bytes()
            self.assertNotIn(b"ingredients", raw)
            self.assertNotIn(b"allergens", raw)
        blob = bytearray(_bundle.encode({"a": 1}))
        self.assertEqual({"a": 1}, _bundle.decode(bytes(blob)))
        blob[-1] ^= 1
        with self.assertRaises(ValueError):
            _bundle.decode(bytes(blob))


class BlockingCallsTest(unittest.TestCase):
    def test_page_service(self):
        s = PageService(10, 1.0, _data=pages_data(latency=0.1, failures={("book1", 2): 1}))
        t0 = time.monotonic()
        self.assertEqual("book2 2", parse_recipes(s.parse_page_blocking("book2", 2))[0].title)
        self.assertGreaterEqual(time.monotonic() - t0, 0.095)
        with self.assertRaises(TransientError):
            s.parse_page_blocking("book1", 2)
        self.assertEqual("book1 2", parse_recipes(s.parse_page_blocking("book1", 2))[0].title)
        with self.assertRaises(TimeoutError):
            s.parse_page_blocking("book1", 1, timeout=0.05)
        with self.assertRaises(UnknownPage):
            s.parse_page_blocking("book2", 3)

    def test_food_service(self):
        s = FoodService(10, 0, _data=foods_data(), _seed=0)
        self.assertEqual("alias", s.lookup_blocking("alias").name)
        for _ in range(2):
            with self.assertRaises(TransientError):
                s.lookup_blocking(FAILS_TWICE)
        self.assertEqual(FAILS_TWICE, s.lookup_blocking(FAILS_TWICE).name)
        t0 = time.monotonic()
        with self.assertRaises(TimeoutError):
            s.lookup_blocking(HANGS, timeout=0.2)  # the first attempt never answers
        self.assertGreaterEqual(time.monotonic() - t0, 0.19)
        self.assertEqual(HANGS, s.lookup_blocking(HANGS, timeout=0.2).name)

    def test_blocking_and_async_share_the_rate_limit(self):
        s = PageService(4, 1.0, _data=pages_data())
        for _ in range(2):
            s.parse_page_blocking("book1", 1)
            run(s.parse_page("book1", 1))
        with self.assertRaises(RateLimited):
            s.parse_page_blocking("book1", 1)


class OtherThreadsTest(unittest.TestCase):
    """A service answers only the thread that created it; other threads' calls use nothing up."""

    def test_blocking_calls_from_a_thread_pool(self):
        from concurrent.futures import ThreadPoolExecutor
        s = PageService(1, 1.0, _data=pages_data())
        with ThreadPoolExecutor(2) as pool:
            with self.assertRaisesRegex(RuntimeError, "only the thread that created it"):
                pool.submit(s.parse_page_blocking, "book1", 1).result()
        s.parse_page_blocking("book1", 1)  # the one request in the bucket was still there

    def test_to_thread(self):
        s = FoodService(10, 0, _data=foods_data(), _seed=0)

        async def main():
            return await asyncio.to_thread(s.lookup_blocking, "alias")
        with self.assertRaises(RuntimeError):
            run(main())
        self.assertEqual("alias", s.lookup_blocking("alias").name)

    def test_event_loop_in_another_thread(self):
        import threading
        s = PageService(10, 0, _data=pages_data())
        seen = []

        def worker():
            try:
                asyncio.run(s.parse_page("book1", 1))
                seen.append("answered")
            except RuntimeError:
                seen.append("refused")
        t = threading.Thread(target=worker)
        t.start()
        t.join()
        self.assertEqual(["refused"], seen)
        run(s.parse_page("book1", 1))


class BlockingOnALoopTest(unittest.TestCase):
    """A blocking call on a running event loop is refused and uses nothing up."""

    def test_page_and_food_services(self):
        p = PageService(1, 1.0, _data=pages_data())
        f = FoodService(1, 0, _data=foods_data(), _seed=0)

        async def main():
            with self.assertRaisesRegex(RuntimeError, "running event loop"):
                p.parse_page_blocking("book1", 1)
            with self.assertRaisesRegex(RuntimeError, "running event loop"):
                f.lookup_blocking("alias", timeout=1)
            await p.parse_page("book1", 1)  # the one request in the bucket was still there
        run(main())
        f.lookup_blocking("alias")


class SharedStateTest(unittest.TestCase):
    """The bundled services' rate limit and call counts are shared by the program's processes."""

    def run_check(self, method, early):
        import os
        import subprocess
        import sys
        here = pathlib.Path(__file__).resolve().parent
        r = subprocess.run([sys.executable, str(here / "processes_check.py"), method, early], capture_output=True,
                           text=True, timeout=120, env={**{k: v for k, v in os.environ.items() if not k.startswith("COOKBOOK_")},
                                "PYTHONPATH": str(here.parent)})  # a fresh program, not this test's services
        self.assertEqual(0, r.returncode, r.stderr)
        return json.loads(r.stdout)

    def test_processes_share_one_service(self):
        import multiprocessing
        shared = {"parent": ["transient", "unknown", "unknown", "unknown"], "child": ["limited", "ok"],
                  "second in parent": "ServiceInUse"}
        for method in multiprocessing.get_all_start_methods():  # fork, spawn, forkserver on Linux
            with self.subTest(method=method):
                self.assertEqual(shared, self.run_check(method, "-"))

    def test_processes_started_before_the_service_cannot_reach_it(self):
        import multiprocessing
        for method in multiprocessing.get_all_start_methods():
            with self.subTest(method=method):
                seen = self.run_check(method, "early")
                self.assertEqual("refused", seen["early"])
                if method == "forkserver":
                    self.assertEqual("refused", seen["child"])


class MemoryTest(unittest.TestCase):
    def test_peak_memory_grows(self):
        before = peak_memory()
        self.assertGreater(before, 1_000_000)
        block = bytearray(200_000_000)
        block[::4096] = b"x" * len(block[::4096])  # touch every page
        self.assertGreater(peak_memory(), before + 150_000_000)
        del block


class HandoffTest(unittest.TestCase):
    def test_round_trip(self):
        data = pages_data()
        pages = [("book2", 1, data["pages"][3]["recipes"]), ("book1", 1, data["pages"][0]["recipes"])]
        foods = {"egg": Food("egg", "pareve", "EGG", ("EGG",), None), "eggs": Food("eggs", None, None, (), "egg")}
        with tempfile.TemporaryDirectory() as d:
            path = pathlib.Path(d) / "h.json"
            handoff.write(path, ["book1", "book2"], pages, foods, [("book2", 9)])
            docs, ps, fs, unknown = handoff.read(path)
            raw = json.loads(path.read_text())
        self.assertEqual(["book1", "book2"], docs)
        self.assertEqual([("book1", 1), ("book2", 1)], [(d, p) for d, p, _ in ps])  # document and page order
        self.assertEqual(foods, fs)
        self.assertEqual([("book2", 9)], unknown)
        self.assertEqual(["egg", "eggs"], list(raw["foods"]))
        self.assertEqual("book1 1", raw["pages"][0]["recipes"][0]["title"])


if __name__ == "__main__":
    unittest.main()
