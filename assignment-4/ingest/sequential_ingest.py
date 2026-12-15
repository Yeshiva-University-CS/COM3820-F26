"""HW4 part A: the sequential ingest (given code; do not change it). It is correct, and it is the
baseline your speedup is measured against. Implement ingest.py.

It is synchronous, without asyncio: it makes one blocking service call at a time, every page of
every document the page service has, in order, then every ingredient name of every recipe, in
order, following redirects. It retries transient failures, waits out rate limits, and gives up on
a lookup that takes too long and tries it again. With --deadline it stops looking up names that many seconds after it started and writes
the names resolved by then. Last it prints the process's peak memory.

Run (from the ingest folder):
    uv run sequential_ingest.py [--rate R] [--food-rate F] [--time-scale S] [--deadline SECONDS]
                             [--out FILE]
"""
import argparse
import time

from cookbook import (FoodService, PageService, RateLimited, TransientError, UnknownPage, handoff,
                      parse_recipes, peak_memory_line)

LOOKUP_TIMEOUT = 3.0  # service seconds before a lookup is given up and tried again


def arguments():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--rate", type=float, default=40, help="page calls per service second")
    p.add_argument("--food-rate", type=float, default=100, help="food calls per service second")
    p.add_argument("--time-scale", type=float, default=1.0)
    p.add_argument("--deadline", type=float, default=None, help="seconds after the start to write the file")
    p.add_argument("--out", default="handoff.json")
    return p.parse_args()


def lap(phase, since, what):
    now = time.monotonic()
    print(f"{phase:<11} {(now - since) * 1000:9.1f} ms  {what}")
    return now


def main(args, t0):
    deadline_at = None if args.deadline is None else t0 + args.deadline
    pages_service = PageService(args.rate, args.time_scale)
    docs = list(pages_service.documents())

    # 1. Pages, one call at a time.
    pages, unknown, retries, limited = [], [], 0, 0
    for doc in docs:
        for page in range(1, pages_service.documents()[doc] + 1):
            while True:
                try:
                    pages.append((doc, page, pages_service.parse_page_blocking(doc, page)))
                    break
                except TransientError:
                    retries += 1
                except RateLimited as e:
                    limited += 1
                    time.sleep(e.retry_after)
                except UnknownPage:
                    unknown.append((doc, page))
                    print(f"    {doc} page {page}: unknown")
                    break
    recipes = [r for _, _, text in pages for r in parse_recipes(text)]
    t1 = lap("pages", t0, f"{len(docs)} documents, {len(pages)} pages, {len(recipes)} recipe objects, "
                          f"{retries} retries, {limited} rate-limited, {len(unknown)} unknown")

    # 2. Names, one call at a time, following redirects, until the deadline.
    food_service = FoodService(args.food_rate, args.time_scale)
    timeout = max(0.1, LOOKUP_TIMEOUT * args.time_scale)
    answers = {}  # name -> Food (a food or a redirect)
    calls = retries = limited = timeouts = 0
    stopped = False
    for recipe in recipes:
        names = dict.fromkeys(n for ing in recipe.ingredients for n in ing.names)  # distinct, in order
        for start in names:
            name = start
            while name is not None and not stopped:
                if name in answers:
                    name = answers[name].redirect
                    continue
                left = None if deadline_at is None else deadline_at - time.monotonic()
                if left is not None and left <= 0:
                    stopped = True
                    break
                calls += 1
                try:
                    answers[name] = food_service.lookup_blocking(name, timeout if left is None else min(timeout, left))
                except TimeoutError:
                    timeouts += 1
                except TransientError:
                    retries += 1
                except RateLimited as e:
                    limited += 1
                    time.sleep(e.retry_after if left is None else min(e.retry_after, left))
        if stopped:
            break
    t2 = lap("foods", t1, f"{calls} calls, {len(answers)} names answered, {retries} retries, "
                          f"{limited} rate-limited, {timeouts} timed out")

    # 3. The hand-off file.
    handoff.write(args.out, docs, pages, answers, unknown)
    lap("write", t2, args.out)
    print(f"total {(time.monotonic() - t0) * 1000:.1f} ms")


if __name__ == "__main__":
    start = time.monotonic()
    main(arguments(), start)
    print(peak_memory_line())
