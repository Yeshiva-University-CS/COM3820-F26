"""Text normalization for the cookbook (given code; Java's edu.yu.parallel.cookbook.Normalize
gives the same names for every ingredient line of the cookbook). Pure, deterministic, standard
library only.

  tokenize(text)          -> lowercase words: search words, title prefixes
  ingredient_names(ing)   -> canonical names of the foods an ingredient line names
                             ("butter or margarine" -> ("butter", "margarine"))
  ingredient_terms(ing)   -> the set of words in those names (what an "include" term matches)

Rules for ingredient_names, in order:
  1. Start from the item: the line without quantity, unit and the note after the first comma.
  2. Fold case and accents; drop parentheses, brackets, brand marks and "*".
  3. Cut a preparation tail: " cut ", " to ", " then ", " as ", " plus ", " - ", " mixed with ", " from ",
     " for ", " such as ", " in ", " into ", " use ", " stir ", " peeled", " (optional)".
  4. Split alternatives and lists: " or ", " and ", " & ", "/", " with " (except fixed names
     such as "half and half", "sweet and sour").
     A one-word part that names no food alone (red, olive, chicken, ...) shares the last
     part's final word: "olive or canola oil" -> olive oil, canola oil. If cutting the tail
     leaves no name, the uncut text is used ("pinches - oregano").
  5. In each part: spell variants per word (parve -> pareve); drop numbers and one-letter
     words; "juice of lemon" -> "lemon juice", rind, peel and zest of X -> "X zest"; each word
     singular (suffix rules plus an exception table); drop descriptor words (chopped, fresh,
     large, ...), then leading unit and amount words (cup, oz, can, handful, pinch, ...),
     keeping at least one word; a name that is only a unit word is dropped.
  6. The synonym table on the whole name (scallion -> green onion, vanilla -> vanilla extract).
  Empty parts are dropped; duplicates keep their first position.
"""
import re
import unicodedata

_WORD = re.compile(r"[a-z0-9]+")


def _fold(text):
    """Lowercase, strip accents, unify apostrophes and dashes."""
    text = unicodedata.normalize("NFKD", text)
    text = "".join(c for c in text if not unicodedata.combining(c))
    for a, b in (("’", "'"), ("‘", "'"), ("–", "-"), ("—", "-"), ("⁄", "/")):
        text = text.replace(a, b)
    return text.lower()


def tokenize(text):
    """Lowercase words of letters and digits; apostrophes are dropped (cook's -> cooks)."""
    if not text:
        return []
    return _WORD.findall(_fold(text).replace("'", ""))


# Units and amounts; dropped only at the start of a name.
AMOUNTS = set("""
cup cups c tablespoon tablespoons tbsp tbs tbls tbl tb t teaspoon teaspoons tsp
pound pounds lb lbs ounce ounces oz ozs pint pints pt quart quarts qt gram grams g kg ml l liter liters
can cans package packages pkg pkgs bag bags box boxes jar jars bottle bottles container containers
envelope envelopes packet packets stick sticks bunch bunches head heads slice slices piece pieces
pinch dash dashes handful handfuls drop drops bit splash sprinkle sprig sprigs clove cloves
inch in each roll rolls carton cartons tub tubs block blocks stalk stalks cube cubes gr pckg pc pcs
""".split())

# Preparation, size, state or quality; they never name the food.
DESCRIPTORS = set("""
fresh freshly frozen thawed dried dry canned cooked uncooked raw ripe
chopped minced diced sliced grated shredded crushed cubed halved quartered peeled seeded
pitted cored trimmed beaten melted softened soft cold warm hot heated boiling lukewarm room temperature
finely coarsely roughly thinly thickly lightly well very about approximately heaping heaped
level packed firmly loosely small medium large lg med sm extra jumbo big little whole good quality
organic optional divided additional more taste needed desired garnish serving generous scant
rinsed drained prepared skinless boneless assorted sauteed unbleached less than few some
a an the of your and or plus add amount same slivered regular strong to two three four
""".split())

# Names containing "and"/"with" that are one food.
FIXED = ("half and half", "sweet and sour", "macaroni and cheese", "salt and pepper seasoning")

# A one-word alternative that names no food alone: "olive or canola oil", "red or green pepper".
MODIFIERS = set("""
red green yellow orange white black purple brown dark light sweet hot
olive canola vegetable corn peanut sesame sunflower safflower coconut
chicken beef turkey veal wine cider rice balsamic dijon soy tamari snow snap
apricot peach strawberry raspberry cherry grape lemon lime
""".split())

# Whole-item abbreviations (after folding, without spaces and dots).
ABBREVIATIONS = {"bs": "baking soda", "bp": "baking powder", "evoo": "olive oil"}

# Spelling variants, word by word, before anything else.
SPELLING = {
    "parve": "pareve", "catsup": "ketchup", "chilli": "chili", "chile": "chili", "mayo": "mayonnaise",
    "cinn": "cinnamon", "yoghurt": "yogurt", "zuchini": "zucchini", "zucchinis": "zucchini",
    "confectioner": "confectioners", "confectioners'": "confectioners", "soldium": "sodium",
    "linquini": "linguine", "linguini": "linguine", "avocadoes": "avocados",
    "worchestershire": "worcestershire", "worcester": "worcestershire", "balck": "black",
    "reg": "regular", "zuchinni": "zucchini", "zuchinnis": "zucchini", "zuchini": "zucchini", "sug": "sugar", "spenda": "splenda",
}

# Plural -> singular where the suffix rules are wrong.
IRREGULAR = {
    "leaves": "leaf", "loaves": "loaf", "halves": "half",
    "potatoes": "potato", "tomatoes": "tomato", "mangoes": "mango",
    "radishes": "radish", "peaches": "peach",
    "molasses": "molasses", "hummus": "hummus", "couscous": "couscous", "asparagus": "asparagus",
    "citrus": "citrus", "swiss": "swiss", "grits": "grits", "oats": "oats", "greens": "greens",
    "brussels": "brussels", "chives": "chive", "olives": "olive", "cloves": "clove",
    "glass": "glass", "bass": "bass", "series": "series", "craisins": "craisin",
    "noodles": "noodle", "doritos": "dorito", "lentils": "lentil", "cookies": "cookie",
}

# Whole-name synonyms, after singular.
SYNONYMS = {
    "confectioners sugar": "powdered sugar", "confectioner sugar": "powdered sugar", "icing sugar": "powdered sugar",
    "scallion": "green onion", "spring onion": "green onion",
    "garbanzo bean": "chickpea", "garbanzo": "chickpea",
    "all purpose flour": "flour", "allpurpose flour": "flour", "plain flour": "flour", "white flour": "flour",
    "granulated sugar": "sugar", "white sugar": "sugar", "caster sugar": "sugar",
    "kosher salt": "salt", "sea salt": "salt", "table salt": "salt", "coarse salt": "salt",
    "extra virgin olive oil": "olive oil", "virgin olive oil": "olive oil",
    "vanilla": "vanilla extract", "pure vanilla extract": "vanilla extract",
    "baking cocoa": "cocoa", "cocoa powder": "cocoa", "unsweetened cocoa": "cocoa",
    "unsweetened cocoa powder": "cocoa",
    "dijon style mustard": "dijon mustard", "dijon": "dijon mustard",
    "white": "egg white", "pam": "cooking spray", "vegetable cooking spray": "cooking spray",
}

_TAIL = re.compile(r"\s+-\s.*$|\s+(?:cut|to|then|you|as|plus|mixed with|from|for|such as|in|into|use|using|stir|peeled|"
                   r"if|at|about|approximately|optional)\b.*$")
_SPLIT = re.compile(r"\s+or\s+|\s+and\s+|\s*&\s*|/|\s+with\s+|\s*\+\s*")
_OF = re.compile(r"^(juice|zest|rind|peel|grated rind|grated zest)\s+(?:of\s+)?(.+)$")


def _singular(w):
    if w in IRREGULAR:
        return IRREGULAR[w]
    if len(w) <= 3 or w.endswith(("ss", "us", "is")):
        return w
    if w.endswith("ies"):
        return w[:-3] + "y"
    if w.endswith(("ches", "shes", "xes", "sses", "zes", "oes")):
        return w[:-2]
    if w.endswith("s"):
        return w[:-1]
    return w


def _name(part):
    words = [SPELLING.get(w, w) for w in _WORD.findall(part)]
    words = [w for w in words if not w.isdigit() and len(w) > 1]
    m = _OF.match(" ".join(words))
    if m:
        words = m.group(2).split() + ["juice" if m.group(1) == "juice" else "zest"]
    words = [_singular(w) for w in words]
    kept = [w for w in words if w not in DESCRIPTORS]
    while len(kept) > 1 and kept[0] in AMOUNTS:
        kept = kept[1:]
    if not kept or (len(kept) == 1 and kept[0] in AMOUNTS and kept[0] not in ("clove", "stick", "sprinkle")):
        return None
    s = " ".join(kept)
    return SYNONYMS.get(s, s)


def ingredient_names(ing):
    """Canonical names of the foods an ingredient names: an Ingredient, a dict with "item", or a string.

    Returns a tuple, usually of one name; empty if the item names no food.
    """
    item = ing if isinstance(ing, str) else (ing["item"] if isinstance(ing, dict) else ing.item)
    if not item:
        return ()
    s = _fold(item)
    s = re.sub(r"\([^)]*\)?|\[[^\]]*\]?|[®™©*.]", " ", s)
    s = re.sub(r"(\w)'s\b", r"\1s", s).replace("'", "")
    s = re.sub(r"(?<=[a-z])-(?=[a-z])", " ", s)
    s = re.sub(r"\s+", " ", s).strip()
    if s.replace(" ", "") in ABBREVIATIONS:
        return (ABBREVIATIONS[s.replace(" ", "")],)
    return _names(_TAIL.sub("", s)) or _names(s.replace(" - ", " "))


def _names(s):
    parts = [s] if any(f in s for f in FIXED) else [p.strip() for p in _SPLIT.split(s)]
    # Shared head: "olive or canola oil", "red and green pepper": a one-word part that cannot
    # stand alone takes the last part's final word.
    last = parts[-1].split()
    if len(parts) > 1 and len(last) > 1:
        parts = [p + " " + last[-1] if p in MODIFIERS and not p.endswith(last[-1]) else p
                 for p in parts[:-1]] + [parts[-1]]
    names = []
    for p in parts:
        n = _name(p)
        if n and n not in names:
            names.append(n)
    return tuple(names)


def ingredient_terms(ing):
    """All words of the ingredient's names; an include term matches when all its words are here."""
    return frozenset(w for n in ingredient_names(ing) for w in n.split())
