"""Helper for test_cookbook.SharedStateTest: run in a fresh interpreter with the start method as
argument. Prints one JSON object with what the parent and its child saw."""
import json
import multiprocessing as mp
import sys
import time

from cookbook import PageService, RateLimited, TransientError, UnknownPage, _bundle


SETTINGS = (4, 10.0)  # 4 calls per service second, a service second is 10 s: burst 4, refill 0.4 a second


def call(service, doc, page):
    try:
        service.parse_page_blocking(doc, page)
        return "ok"
    except TransientError:
        return "transient"
    except RateLimited:
        return "limited"
    except UnknownPage:
        return "unknown"  # admitted: it used up one request, at once


def child(doc, page, inherited, out):
    try:
        service = inherited if inherited is not None else PageService(*SETTINGS)
    except RuntimeError:
        out.put("refused")
        return
    first = call(service, "nowhere", 1)
    while (then := call(service, doc, page)) == "limited":
        time.sleep(0.5)
    out.put([first, then])


def early_child(out):
    try:
        PageService(*SETTINGS)
        out.put("created")
    except RuntimeError:
        out.put("refused")


if __name__ == "__main__":
    ctx = mp.get_context(sys.argv[1])
    pages = _bundle.load(_bundle.PAGES)["pages"]
    failing = min((p for p in pages if p["failures"] == 1), key=lambda p: p["latency"])
    out = ctx.Queue()
    seen = {}
    if sys.argv[2] == "early":
        # A process started before the program's first service (for forkserver, this also starts
        # the fork server, whose later children then cannot reach the service either).
        early = ctx.Process(target=early_child, args=(out,))
        early.start()
        early.join()
        seen["early"] = out.get()
    service = PageService(*SETTINGS)
    seen["parent"] = [call(service, failing["doc"], failing["page"])]  # attempt 1 fails; 1 request used
    seen["parent"] += [call(service, "nowhere", 1) for _ in range(3)]  # all 4 requests used
    inherited = service if sys.argv[1] == "fork" else None
    c = ctx.Process(target=child, args=(failing["doc"], failing["page"], inherited, out))
    c.start()
    c.join()
    seen["child"] = out.get()  # over the shared limit at once; then attempt 2 of the page succeeds
    try:
        PageService(*SETTINGS)
    except Exception as e:
        seen["second in parent"] = type(e).__name__
    print(json.dumps(seen))
