# Assignment 3: Recipe Database

COM-3820 Parallel Programming, Fall 2026.

## Background

A family cookbook was scanned into two PDFs (`cookbook1.pdf` and `cookbook2.pdf`, 541 pages, printed and handwritten). I want a database of its recipes: every recipe as structured data, an index over the recipes' names, ingredients and keywords, and a list of recipes that are near-duplicates of each other.

Reading a scanned page takes a vision model, which runs as a remote service. You send it an image of a page, and it returns the recipes on that page as JSON. The library I am giving you contains a stand-in for that service, `PageService`, which behaves like a hosted model API: each call takes time, some calls fail and must be retried, and the service enforces a rate limit.

The rate limit works the way it does on a real hosted API. The service accepts at most a fixed number of calls per second; that number is the rate. If you start calls faster than that, the extra calls are rejected immediately, without doing any work, and the service tells you how long to wait before it will accept another call. Every call that is accepted counts toward the limit, whether it succeeds or fails.

I am giving you `Sequential.java`, which builds the whole database correctly, one thing at a time. Your job is to write `Parallel.java`, which produces exactly the same result as fast as you can make it.

## What I am giving you

```
assignment-3/
  pom.xml
  src/main/java/edu/yu/parallel/
    Sequential.java          the sequential pipeline (do not change)
    Parallel.java            yours to write
    cookbook/                the library (do not change)
  src/main/resources/edu/yu/parallel/cookbook/pages.bin
                             the page service's data (do not read; see the rules)
  src/test/java/edu/yu/parallel/cookbook/
                             the library's unit tests
```

The two PDFs are not in the repository; download them from the course page and keep them outside `assignment-3/`.

### What the program does

`Sequential.java` builds the database in five steps, one after the other, and prints one line per step with its time:

1. Ingest: render every page of every PDF to an image and send it to the page service, which returns the recipes on the page.
2. Assemble: join recipes that continue over several pages, then number all recipes.
3. Index: build the index over the recipes' names, ingredients and keywords.
4. Dump: compute a SHA-256 of the recipes and the index, which identifies the result.
5. Near-duplicates: find every pair of recipes that are near-duplicates of each other.

Then it prints the duplicate pairs and the total time.

### The library

The classes in `edu.yu.parallel.cookbook` do the work of each step. Their Javadoc is the specification: read it, and `Sequential.java`, to learn how to use them, including which methods are safe to call from several threads. `mvn javadoc:javadoc` writes it as HTML to `target/reports/apidocs/`.

## The assignment

Implement `edu.yu.parallel.Parallel`. Its `main` takes the same arguments as `Sequential` and must produce the same result:

- the same SHA-256 on the `dump` line, and with `--dump FILE`, an identical file;
- the same duplicate pairs, printed in the same order and format;
- the same output format as `Sequential`: one line per step, the duplicate pairs, the total.

Make it as fast as you can. I will time it at time scale 1 on my machine, which has 20 cores.

Your program must also work well in settings other than the standard one. I will run it with other rates (`--rate`, the number of calls per second the page service accepts, explained in the background above), on fewer cores, and on other sets of the PDFs (for example only one of them), and compare each run with `Sequential`'s result for the same input. Do not tune your program to one machine or one rate.

`Parallel.java` comes with the argument parsing done; replace the exception with your implementation. You may add classes in the package `edu.yu.parallel` or in subpackages of it that you create (not in `edu.yu.parallel.cookbook`).

## Rules

1. Do not change `Sequential.java`, anything in `edu.yu.parallel.cookbook`, `pages.bin` or the library's tests. I grade with the original files.
2. Libraries: only the JDK, the `cookbook` library and Apache Commons Lang (`org.apache.commons.lang3`, already in the pom). Do not add dependencies to the pom.
3. The library's own dependencies (org.json, PDFBox, jbig2-imageio) are on the classpath for the library's use only. Your code may not use them directly.
4. No streams and no async: no `java.util.stream` (sequential or parallel) and no `CompletableFuture` or other async composition.
5. No virtual threads: platform threads only.
6. Every recipe must come from `PageService.parsePage` on a page you rendered. Reading, decoding or copying `pages.bin` any other way is not allowed.
7. Create the page service as `Sequential` does: `PageService.getInstance(rate, timeScale)`, with the rate and the time scale from the command line.
8. Near-duplicates: call `Similarity.isDuplicate` on every pair of canonical texts, as `Sequential` does. Do not compute the similarity any other way (no other edit-distance algorithm, no pruning or early exit, no skipping pairs). Computing each recipe's canonical text once, as `Sequential` does, is fine.
9. Near-duplicates start only after ingest, joining and numbering are complete.

## Building and running

You need Java 21 and Maven. In `assignment-3/`:

```bash
mvn package
```

This runs the library's tests and builds `target/recipe-db-1.0.jar`, which contains everything needed to run:

```bash
java -cp target/recipe-db-1.0.jar edu.yu.parallel.Sequential [--rate R] [--time-scale S] [--dump FILE] path/to/cookbook1.pdf path/to/cookbook2.pdf
java -cp target/recipe-db-1.0.jar edu.yu.parallel.Parallel   [--rate R] [--time-scale S] [--dump FILE] path/to/cookbook1.pdf path/to/cookbook2.pdf
```

`--rate` sets the page service's rate limit in calls per (service) second; the default is 40. The time scale multiplies the service's delays and the length of a service second, which the rate limit is measured in. 1 is the real setting; 0.1 makes the service ten times faster and allows ten times as many calls per real second; 0 removes all delays and the rate limit. A sequential run at time scale 1 takes about 7 minutes. Check correctness at a small time scale; measure at 1.

## Write-up

Submit `DESIGN.md` in `assignment-3/` with:

- your design for each step: what you parallelized, how, and why; and for steps you left sequential, why;
- these measurements, all at time scale 1, with your explanation of each result:
  1. total wall time with 1, 2, 4, 8, 16 and 20 threads (or whatever your concurrency settings are; say what you varied);
  2. near-duplicates with at least two different ways of dividing the work into tasks, one of which is one task per thread (as many tasks as threads);
  3. total wall time at `--rate 10`, `--rate 40` and `--rate 120`;
- what limits your program's speed now, at each of the three rates.

Tell me what machine and how many cores you measured on. The numbers must come from your own runs, and your submission must include a way to repeat each measurement (command-line options or a constant to change, described in `DESIGN.md`). I will repeat some of them on my machine: numbers I cannot reproduce, or explanations that do not match your code, lose write-up credit.

## Use of AI tools

You may use AI assistants. If you do, tell me in `DESIGN.md` which ones and what you used them for. You are responsible for every line of code and every number and explanation you submit, as described above.

## Grading

- Correctness: the hash, the dump and the duplicate pairs must equal `Sequential`'s, on every one of several runs, in the standard setting and in every other setting I test.
- Other settings: other rates, fewer cores and other sets of PDFs, at time scale 1. Each run must be correct, and I compare its wall time with my reference solution's time in the same setting.
- Performance: wall time at time scale 1 on my machine in the standard setting (rate 40, 20 cores, both PDFs), the median of several runs. Full credit at 25 s or less, decreasing evenly to no credit at 60 s.
- Rules: I check them in the code; breaking a rule can cost the performance score or more.
- Write-up: `DESIGN.md`, as above.

## Submission

- All submitted assignments must be checked into the [YU GitHub system](https://github.com/Yeshiva-University-CS), into the **PP-COM3820** branch that you created for this course.
- This assignment will be checked into the `/assignment-3` folder. That is, your `pom.xml` file will be in this directory, and so will your `DESIGN.md`.
- Put all your code in `edu.yu.parallel` or a subpackage of it (other than `edu.yu.parallel.cookbook`).
