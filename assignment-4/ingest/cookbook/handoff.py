"""The hand-off file between part A (this ingest) and part B (the Java report).

JSON, UTF-8::

    {"format": 1,
     "documents": ["cookbook1", "cookbook2"],
     "pages": [{"doc": "cookbook1", "page": 1, "recipes": [<recipe objects>]}, ...],
     "unknown_pages": [{"doc": ..., "page": ...}, ...],
     "foods": {"salt": {"kashrut": "pareve", "group": "SEASONING", "allergens": [],
                        "redirect": null}, ...}}

- ``pages``: every page of the documents, in document order (as given) and page order, with the
  recipe objects exactly as the page service returned them.
- ``unknown_pages``: pages the service answered with UnknownPage (none for the real cookbooks).
- ``foods``: every name the food service answered, redirect answers included, sorted by name.
  A name that was never answered (for example at a deadline) is absent.
"""
import json
import os
import pathlib

from .services import Food

FORMAT = 1


def write(path, documents, pages, foods, unknown_pages=()):
    """Write the hand-off file.

    documents: document names, in order. pages: (doc, page, recipes_json) tuples, where
    recipes_json is the text parse_page returned. foods: dict name -> Food. unknown_pages: (doc,
    page) tuples. The file appears complete or not at all (written to a temporary file, then
    renamed).
    """
    data = {
        "format": FORMAT,
        "documents": list(documents),
        "pages": [{"doc": d, "page": p, "recipes": json.loads(text)}
                  for d, p, text in sorted(pages, key=lambda x: (list(documents).index(x[0]), x[1]))],
        "unknown_pages": [{"doc": d, "page": p} for d, p in sorted(unknown_pages)],
        "foods": {n: foods[n].to_json() for n in sorted(foods)},
    }
    path = pathlib.Path(path)
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    os.replace(tmp, path)


def read(path):
    """The file's contents: (documents, pages, foods, unknown_pages), with pages as (doc, page,
    recipes_json) tuples and foods as dict name -> Food."""
    data = json.loads(pathlib.Path(path).read_text(encoding="utf-8"))
    if data.get("format") != FORMAT:
        raise ValueError(f"{path}: unsupported hand-off format")
    pages = [(p["doc"], p["page"], json.dumps(p["recipes"], ensure_ascii=False)) for p in data["pages"]]
    foods = {n: Food.from_json(n, d) for n, d in data["foods"].items()}
    unknown = [(u["doc"], u["page"]) for u in data["unknown_pages"]]
    return data["documents"], pages, foods, unknown
