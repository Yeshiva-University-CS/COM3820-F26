"""HW4 part A: your ingest. Do what sequential_ingest.py does, as fast as you can, with asyncio.

Get every page of every document the page service has and look up every ingredient name of every recipe in
the food service, following redirects; write the hand-off file (cookbook.handoff.write). The
file must be the same as the sequential ingest's. With --deadline, write it within that many
seconds of starting, with the names resolved by then. See the assignment's rules for what you
may and may not use.

Run (from the ingest folder):
    uv run ingest.py [--rate R] [--food-rate F] [--time-scale S] [--deadline SECONDS]
                  [--out FILE]
The time scale multiplies the services' delays and the length of a service second: 1 is the real
setting, 0 removes delays and rate limits. Develop at 0 or 0.1; measure at 1.
"""
import argparse
import asyncio
import time

from cookbook import peak_memory_line


def arguments():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("--rate", type=float, default=40, help="page calls per service second")
    p.add_argument("--food-rate", type=float, default=100, help="food calls per service second")
    p.add_argument("--time-scale", type=float, default=1.0)
    p.add_argument("--deadline", type=float, default=None, help="seconds after the start to write the file")
    p.add_argument("--out", default="handoff.json")
    return p.parse_args()


async def main(args, t0):
    raise NotImplementedError("ingest is not implemented yet")


if __name__ == "__main__":
    start = time.monotonic()
    asyncio.run(main(arguments(), start))
    print(peak_memory_line())
