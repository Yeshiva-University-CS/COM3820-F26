"""Cookbook services for COM3820 HW4, part A (given code; do not change it).

    import asyncio
    from cookbook import PageService, FoodService, parse_recipes, handoff

    async def main():
        pages = PageService(rate=40, time_scale=1.0)
        foods = FoodService(rate=100, time_scale=1.0)
        text = await pages.parse_page("cookbook1", 7)   # may raise RateLimited, TransientError
        for recipe in parse_recipes(text):
            for ingredient in recipe.ingredients:
                for name in ingredient.names:            # canonical names
                    food = await foods.lookup(name)      # a Food or a redirect; may never return

See services.py for the services' behaviour, recipes.py for the recipe objects, normalize.py for
how names are made, handoff.py for the file part B reads. The services can also be called with
blocking functions (parse_page_blocking, lookup_blocking), as sequential_ingest.py does.
"""
import sys

if sys.version_info < (3, 14):
    raise RuntimeError(f"HW4 needs Python 3.14 or later; this is {sys.version.split()[0]} (run it with uv run, which picks 3.14)")

from . import handoff  # noqa: E402
from .memory import peak_memory, peak_memory_line
from .normalize import ingredient_names, ingredient_terms, tokenize
from .recipes import Continuation, Ingredient, Recipe, parse_recipes
from .services import (Food, FoodService, PageService, RateLimited, ServiceError, ServiceInUse,
                       TransientError, UnknownFood, UnknownPage)

__all__ = ["PageService", "FoodService", "Food", "parse_recipes", "Recipe", "Ingredient", "Continuation",
           "ServiceError", "RateLimited", "TransientError", "UnknownPage", "UnknownFood", "ServiceInUse",
           "tokenize", "ingredient_names", "ingredient_terms", "handoff", "peak_memory", "peak_memory_line"]
