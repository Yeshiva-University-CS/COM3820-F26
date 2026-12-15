# Assignment 4: Recipe Report

COM-3820 Parallel Programming, Fall 2026.

## Background

In Assignment 3 you built a database of the recipes in the family cookbook. Now I want a report about them: which foods the recipes use, their kashrut, their allergens, which foods go together. For that, every ingredient of every recipe has to be looked up in a food database, which is another remote service.

The work splits into two kinds, and you will do each in the language and with the tool that suits it:

- Part A, in Python with asyncio: everything that waits. Get every page's recipes from the page service and every ingredient name's food from the food service, and write what you received to a file, the hand-off file. This part spends nearly all its time waiting for the two services; it does very little computing.
- Part B, in Java with streams: everything that computes. Read a hand-off file, assemble the recipes, compute the report, and find the recipes that are near-duplicates of each other. This part never waits for a service; it spends its time computing.

The two parts meet only at the hand-off file. Each part has a given sequential program that is correct; your job in each is to write the program that produces exactly the same result as fast as you can make it (in part A, apart from deadline runs, below).

### The services

Both services are stand-ins for remote services, built into the given Python package `cookbook`:

- The page service returns the recipes on a page of a cookbook, as a vision model on a server would read them from the page's image. It does the rendering itself, so you do not need the PDFs this time.
- The food service answers a canonical ingredient name (the names you saw in Assignment 3, for example `unsalted butter`) with a food: its kashrut, its food group and its allergens. Some names are answered with a redirect to another name instead, which you then look up; at most two redirects lead to a food.

They behave like hosted APIs:

- Each call takes time. The page service takes about 0.2 to 2 seconds a page. Most food lookups take 0.05 to 0.4 seconds; a few take 1 to 2 seconds.
- Each service has a rate limit: it accepts at most a fixed number of calls per second, the rate. The page service's rate is 40 by default and the food service's 100. Calls started faster than that are rejected at once, without doing any work, with a `RateLimited` error whose `retry_after` says how long to wait before a call will be accepted. Every call that is accepted counts toward the limit, whether it succeeds or fails. The limit is the service's, not your program's: it applies to all the calls your program makes, together.
- Some calls fail with `TransientError`; made again, the same call succeeds after at most two failures.
- Some food lookups never answer: the call waits forever. Another call for the same name answers normally.

As many HTTP client libraries do, each service can be called two ways: with coroutines that you await on an event loop (`parse_page`, `lookup`), or with blocking functions that stop the calling thread until the answer arrives or a timeout passes (`parse_page_blocking`, `lookup_blocking`). Both reach the same service, with the same rate limit, delays and failures. A service answers only the thread that created it: a call from any other thread raises `RuntimeError`. A blocking function called on a running event loop raises `RuntimeError` too.

Which page calls fail is fixed. Which food lookups fail and which hang depends on a seed, the environment variable `COOKBOOK_SEED` (default 0); I test with other seeds.

## What I am giving you

```
assignment-4/
  ingest/                      part A (Python 3.14)
    pyproject.toml, .python-version, uv.lock
    sequential_ingest.py       the sequential ingest (do not change)
    ingest.py                  yours to write
    cookbook/                  the services and helpers (do not change)
    tests/                     the package's unit tests
  recipe-report/               part B (Java 21, Maven)
    pom.xml
    src/main/java/edu/yu/parallel/
      Sequential.java          the sequential report (do not change)
      Parallel.java            yours to write
      cookbook/                the library (do not change)
    src/test/java/edu/yu/parallel/cookbook/
                               the library's unit tests
```

### Part A: the ingest

`sequential_ingest.py` does part A synchronously, one blocking call at a time.

1. Pages: every page of the documents, in order, from the page service.
2. Foods: the canonical names of every ingredient of every recipe (`Ingredient.names`), in order, each distinct name looked up once in the food service, following redirects. A lookup that does not answer in time is given up and tried again.
3. Write the hand-off file with `cookbook.handoff.write`.

It prints one line per step with its time and some counts, then the total time and the process's peak memory. The package's docstrings are the specification of the services and helpers: start with `cookbook/__init__.py`, then `services.py`, `recipes.py` and `handoff.py`.

### Part B: the report

`Sequential.java` does part B in four steps, one after the other, and prints one line per step with its time:

1. Read: read the hand-off file (`Handoff.read`).
2. Assemble: join recipes that continue over several pages, then number all recipes, as in Assignment 3.
3. Report: resolve every name through its redirects, compute the report's items, and print the start of the report's SHA-256, which identifies the result (`--report FILE` writes the whole report).
4. Near-duplicates: find every pair of recipes that are near-duplicates of each other, as in Assignment 3.

Then it prints the duplicate pairs, the total time and the process's peak memory (`Memory.peakLine`). The report's items are defined in the Javadoc of `Report`; `Sequential` computes them with loops. The library's Javadoc is its specification, including which methods are safe to call from several threads. `mvn javadoc:javadoc` writes it as HTML to `target/reports/apidocs/`.

### The hand-off file

JSON, UTF-8, written by `cookbook.handoff.write` and read by `cookbook.handoff.read` in Python and by `Handoff.read` in Java. Its format is in `handoff.py` and in `Handoff.java`. It holds every page with its recipes, and every name the food service answered with its answer. `handoff.write` puts pages and names in a fixed order, so the file does not depend on the order in which your calls finished.

The file contains the cookbook's text: do not commit it (`.gitignore` already excludes `handoff.json`).

## The assignment

### Part A: `ingest.py`

Implement `ingest.py` with asyncio. It takes the same arguments as `sequential_ingest.py` and, without `--deadline`, must produce the same hand-off file: byte for byte the same as `sequential_ingest.py`'s for the same arguments and seed.

Make it as fast as you can. I will time it at time scale 1 on my machine.

With `--deadline S`, your program must write the hand-off file within S seconds of starting, with every page and every answer it has received by then. I will run it with deadlines shorter than it needs, at lower food rates. A deadline run is scored by completeness: the share of the (recipe, name) pairs, each recipe with each of its distinct ingredient names (4691 for both cookbooks), whose name resolves to a food through your file's answers. A file that appears after the deadline scores nothing for that run. I time from the moment I start the command to the moment the file exists, so leave yourself a margin.

`ingest.py` comes with the argument parsing done and prints the peak memory at the end; replace the exception with your implementation. You may add modules in `ingest/` (not in `cookbook/`).

### Part B: `Parallel.java`

Implement `edu.yu.parallel.Parallel` with streams. Its `main` takes the same arguments as `Sequential` and must produce the same result:

- the same SHA-256 prefix on the `report` line, and with `--report FILE`, an identical file;
- the same duplicate pairs, printed in the same order and format;
- the same output format as `Sequential`: one line per step, the duplicate pairs, the total, the peak memory.

Make it as fast as you can. I will time it on my machine on the full hand-off file of my own ingest, so a mistake in part A does not cost you in part B. I will also run it on hand-off files from deadline runs, where some names are not resolved, and compare it with `Sequential` on the same file.

`Parallel.java` comes with the argument parsing done; replace the exception with your implementation. You may add classes in the package `edu.yu.parallel` or in subpackages of it that you create (not in `edu.yu.parallel.cookbook`).

### Both parts

Your programs must work well in settings other than the standard one. I will run part A at other rates (`--rate`, `--food-rate`), and with other seeds, and part B on fewer cores, and compare each run with the sequential program's result in the same setting. Do not tune your programs to one machine, one rate or one seed.

## Rules

Part A:

1. Do not change `sequential_ingest.py`, anything in `cookbook/`, the tests, `pyproject.toml`, `.python-version` or `uv.lock`. I grade with the original files.
2. Python 3.14 and its standard library only: no other packages.
3. asyncio only: no threads or processes, whether you start them yourself or a library starts them for you, and nothing that blocks, including `time.sleep` and the services' blocking functions.
4. Create each service once, as `sequential_ingest.py` does: `PageService(args.rate, args.time_scale)` and `FoodService(args.food_rate, args.time_scale)`. Do not pass them any other argument, and do not set `COOKBOOK_SEED`.
5. Every recipe must come from `PageService.parse_page` and every food from `FoodService.lookup`. Reading, decoding or copying the files in `cookbook/data/` any other way is not allowed.
6. Write the hand-off file with `cookbook.handoff.write`.

Part B:

7. Do not change `Sequential.java`, anything in `edu.yu.parallel.cookbook` or the library's tests. I grade with the original files.
8. Libraries: only the JDK, the `cookbook` library and Apache Commons Lang (`org.apache.commons.lang3`, already in the pom). Do not add dependencies to the pom. The library's own dependency, org.json, is on the classpath for the library's use only: your code may not use it directly.
9. The report with streams and collectors: compute each item of the report with `java.util.stream`. No loops over the recipes, their names or the foods to compute it (a loop that follows one name's redirects is fine).
10. Near-duplicates with a parallel stream: call `Similarity.isDuplicate` on every pair of canonical texts, as `Sequential` does. Do not compute the similarity any other way (no other edit-distance algorithm, no pruning or early exit, no skipping pairs). Computing each recipe's canonical text once, as `Sequential` does, is fine.
11. All parallelism comes from parallel streams on the common pool: no threads, executors or fork-join pools of your own, no `CompletableFuture`, no virtual threads.

## Building and running

### Part A

You need [uv](https://docs.astral.sh/uv/getting-started/installation/), which installs Python 3.14 for you. Run everything with `uv run` in `assignment-4/ingest/`; it reads `.python-version` and uses Python 3.14 whatever else is installed. The package refuses to run on an older Python.

```bash
uv run python -m unittest discover -s tests
```

```bash
uv run sequential_ingest.py [--rate R] [--food-rate F] [--time-scale S] [--deadline SECONDS] [--out FILE]
```

```bash
uv run ingest.py [--rate R] [--food-rate F] [--time-scale S] [--deadline SECONDS] [--out FILE]
```

Both ingest every document the page service has (`cookbook1` and `cookbook2`). The output goes to `handoff.json` unless you give `--out`. `--rate` and `--food-rate` are the two services' rates in calls per (service) second, 40 and 100 by default. To try another seed, set the environment variable for one run:

```bash
COOKBOOK_SEED=7 uv run ingest.py --time-scale 0.1
```

The time scale multiplies the services' delays and the length of a service second, which the rate limits are measured in. 1 is the real setting; 0.1 makes the services ten times faster and allows ten times as many calls per real second; 0 removes all delays and rate limits (lookups still hang). A sequential run at time scale 1 takes about 9 minutes. Check correctness at a small time scale; measure at 1.

### Part B

You need Java 21 and Maven. In `assignment-4/recipe-report/`:

```bash
mvn package
```

This runs the library's tests and builds `target/recipe-report-1.0.jar`, which contains everything needed to run:

```bash
java -cp target/recipe-report-1.0.jar edu.yu.parallel.Sequential --in ../ingest/handoff.json [--report FILE]
```

```bash
java -cp target/recipe-report-1.0.jar edu.yu.parallel.Parallel --in ../ingest/handoff.json [--report FILE]
```

`Sequential` takes about 40 seconds on a full hand-off file. Part B has no time scale: it does not call the services. Any full hand-off file gives the same report, so you can work on part B with a file from `sequential_ingest.py` at time scale 0 before your own ingest works.

## Use of AI tools

You may use AI assistants. If you do, submit `AI.md` in `assignment-4/` saying which ones and what you used them for. You are responsible for every line of code you submit. There is no write-up for this assignment.

## Grading

Part A (55%):

- Correctness (25%): the hand-off file must equal `sequential_ingest.py`'s, on every one of several runs, in the standard setting and in every other setting I test (other rates, other seeds), at time scale 1.
- Performance (15%): wall time at time scale 1 on my machine in the standard setting (rates 40 and 100, seed 0, both documents), the median of several runs. Full credit at 20 s or less, decreasing evenly to no credit at 60 s.
- Performance in other settings (5%): each run's wall time compared with my reference solution's in the same setting: full credit up to 1.5 times the reference's time, decreasing evenly to no credit at 3 times.
- Deadline runs (5%): completeness, compared with my reference solution's in the same setting.
- Peak memory (5%): in the standard setting, the median of the runs, compared with my reference solution's: full credit up to 1.5 times the reference's peak, decreasing evenly to no credit at 3 times.

Part B (45%):

- Correctness (20%): the report hash, the report file and the duplicate pairs must equal `Sequential`'s, on every run, on the full hand-off file and on deadline files.
- Performance on 20 cores (12%): wall time on my machine on the full hand-off file, the median of several runs. Full credit at 5 s or less, decreasing evenly to no credit at 20 s.
- Performance on 8 cores (5%): the same, compared with my reference solution's time on 8 cores: full credit up to 1.5 times the reference's time, decreasing evenly to no credit at 3 times.
- Peak memory (8%): on the full hand-off file, on 20 cores and on 8, the median of the runs, compared with my reference solution's in the same setting: full credit up to 1.5 times the reference's peak, decreasing evenly to no credit at 3 times. I run it with the JVM's default settings, as in the commands above.

Both:

- Peak memory is the most memory your process used at any moment, its high-water mark. I measure it myself, from outside your process; the `peak memory` line your program prints is for you, and measures the same thing on Linux.
- Rules: I check them in the code; breaking a rule can cost the performance score or more. In part B, I read your report code for rule 9.
- `AI.md`: required if you used AI tools; a missing one costs points.

## Submission

- All submitted assignments must be checked into the [YU GitHub system](https://github.com/Yeshiva-University-CS), into the **PP-COM3820** branch that you created for this course.
- This assignment will be checked into the `/assignment-4` folder, with the two projects as given: `assignment-4/ingest/` with your `ingest.py`, and `assignment-4/recipe-report/` with your `Parallel.java` and the `pom.xml` unchanged. I run `ingest.py` and `edu.yu.parallel.Parallel` with the commands above, so keep those names; your other files may have any names. `AI.md`, if any, goes in `assignment-4/`.
- Put all your Java code in `edu.yu.parallel` or a subpackage of it (other than `edu.yu.parallel.cookbook`), and your Python code in `ingest/` outside `cookbook/`.
- Do not commit `handoff.json` or any other hand-off file.
