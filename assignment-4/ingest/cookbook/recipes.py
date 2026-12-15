"""Recipe objects returned by the page service, as frozen dataclasses."""
import json
from dataclasses import dataclass
from typing import Optional

from .normalize import ingredient_names


@dataclass(frozen=True)
class Ingredient:
    text: str  # the line as printed
    quantity: Optional[str]
    unit: Optional[str]
    item: Optional[str]
    note: Optional[str]
    group: Optional[str]  # sub-recipe heading ("Dressing"), None for the main list

    @property
    def names(self) -> tuple:
        """Canonical names of the foods this line names (see normalize.ingredient_names)."""
        return ingredient_names(self)


@dataclass(frozen=True)
class Continuation:
    id: str  # equals the recipe id: the page of part 1 plus position
    part: int  # 1..n
    last: bool  # True on part n


@dataclass(frozen=True)
class Recipe:
    id: str  # "<pdf>/page-NNN#k"; every part of a multi-page recipe carries part 1's id
    pdf: str
    page: int
    section: Optional[str]
    title: str
    source: Optional[str]
    servings: Optional[str]
    times: Optional[str]
    ingredients: tuple  # of Ingredient
    steps: tuple  # of str
    notes: tuple  # of str
    tags: tuple  # of str
    continuation: Optional[Continuation]  # None for a recipe that is whole on its page


_RECIPE_KEYS = ("id", "pdf", "page", "section", "title", "source", "servings", "times",
                "ingredients", "steps", "notes", "tags", "continuation")
_INGREDIENT_KEYS = ("text", "quantity", "unit", "item", "note", "group")


def _recipe(d: dict) -> Recipe:
    if set(d) != set(_RECIPE_KEYS):
        raise ValueError(f"recipe keys {sorted(d)} differ from {sorted(_RECIPE_KEYS)}")
    ings = []
    for i in d["ingredients"]:
        if set(i) != set(_INGREDIENT_KEYS):
            raise ValueError(f"ingredient keys {sorted(i)} differ from {sorted(_INGREDIENT_KEYS)}")
        ings.append(Ingredient(**i))
    c = d["continuation"]
    return Recipe(
        id=d["id"], pdf=d["pdf"], page=d["page"], section=d["section"], title=d["title"],
        source=d["source"], servings=d["servings"], times=d["times"],
        ingredients=tuple(ings), steps=tuple(d["steps"]), notes=tuple(d["notes"]),
        tags=tuple(d["tags"]),
        continuation=None if c is None else Continuation(id=c["id"], part=c["part"], last=c["last"]),
    )


def parse_recipes(json_text: str) -> list:
    """Parse what PageService.parse_page returns (see services.py): a JSON list of recipe objects."""
    data = json.loads(json_text)
    if not isinstance(data, list):
        raise ValueError("expected a JSON list of recipe objects")
    return [_recipe(d) for d in data]
