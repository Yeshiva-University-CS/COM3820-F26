package edu.yu.parallel.cookbook;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text normalization (given code). Call these instead of writing your own, so every submission
 * indexes the same words. Pure and deterministic: safe to call from any thread.
 *
 * <ul>
 *   <li>{@link #tokenize}: lowercase ASCII words of letters and digits; used for titles, keywords
 *       and query words.</li>
 *   <li>{@link #ingredientNames}: canonical names of the foods an ingredient line names
 *       ("butter or margarine" gives butter, margarine).</li>
 *   <li>{@link #ingredientTerms}: the words of those names, sorted.</li>
 * </ul>
 *
 * Rules for ingredientNames, in order:
 * <ol>
 *   <li>Start from the item: the line without quantity, unit and note.</li>
 *   <li>Fold case and accents; drop parentheses, brackets, brand marks and "*".</li>
 *   <li>Cut a preparation tail (" cut ", " to ", " then ", " - ", " for ", " in ", ...).</li>
 *   <li>Split alternatives and lists: " or ", " and ", " &amp; ", "/", " with ", "+" (except
 *       fixed names such as "half and half"). A one-word part that names no food alone (red,
 *       olive, chicken, ...) shares the last part's final word: "olive or canola oil" gives olive
 *       oil, canola oil.</li>
 *   <li>In each part: spelling variants; drop numbers and one-letter words; "juice of lemon"
 *       gives "lemon juice", rind, peel and zest of X give "X zest"; each word singular; drop
 *       descriptor words (chopped, fresh, large, ...), then leading unit and amount words.</li>
 *   <li>Whole-name synonyms (scallion gives green onion, vanilla gives vanilla extract).</li>
 * </ol>
 * Empty parts are dropped; duplicates keep their first position.
 */
public final class Normalize {
    private Normalize() { }

    private static final int U = Pattern.UNICODE_CHARACTER_CLASS;
    private static final Pattern WORD = Pattern.compile("[a-z0-9]+");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern BRACKETS = Pattern.compile("\\([^)]*\\)?|\\[[^\\]]*\\]?|[®™©*.]");
    private static final Pattern POSSESSIVE = Pattern.compile("(\\w)'s\\b", U);
    private static final Pattern HYPHEN = Pattern.compile("(?<=[a-z])-(?=[a-z])");
    private static final Pattern SPACES = Pattern.compile("\\s+", U);
    private static final Pattern TAIL = Pattern.compile(
            "\\s+-\\s.*$|\\s+(?:cut|to|then|you|as|plus|mixed with|from|for|such as|in|into|use|using|stir|peeled|"
            + "if|at|about|approximately|optional)\\b.*$", U);
    private static final Pattern SPLIT = Pattern.compile("\\s+or\\s+|\\s+and\\s+|\\s*&\\s*|/|\\s+with\\s+|\\s*\\+\\s*", U);
    private static final Pattern OF = Pattern.compile("(juice|zest|rind|peel|grated rind|grated zest)\\s+(?:of\\s+)?(.+)", U);

    /** Lowercase words of letters and digits, ASCII only; apostrophes are dropped (cook's gives cooks). */
    public static List<String> tokenize(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) return out;
        Matcher m = WORD.matcher(fold(text).replace("'", ""));
        while (m.find()) out.add(m.group());
        return out;
    }

    /** Canonical names of the foods an ingredient line names; usually one, empty if none. */
    public static List<String> ingredientNames(Ingredient ing) {
        return ingredientNames(ing == null ? null : ing.item());
    }

    /** Canonical names of the foods an item text names ("2 eggs, beaten" style text works too). */
    public static List<String> ingredientNames(String item) {
        if (item == null || item.isEmpty()) return List.of();
        String s = fold(item);
        s = BRACKETS.matcher(s).replaceAll(" ");
        s = POSSESSIVE.matcher(s).replaceAll("$1s").replace("'", "");
        s = HYPHEN.matcher(s).replaceAll(" ");
        s = SPACES.matcher(s).replaceAll(" ").strip();
        String joined = s.replace(" ", "");
        if (ABBREVIATIONS.containsKey(joined)) return List.of(ABBREVIATIONS.get(joined));
        List<String> names = names(TAIL.matcher(s).replaceAll(""));
        return names.isEmpty() ? names(s.replace(" - ", " ")) : names;
    }

    /** The words of the line's names, sorted, without repeats: what an "include" query word matches. */
    public static List<String> ingredientTerms(Ingredient ing) {
        return terms(ingredientNames(ing));
    }

    /** The words of an item text's names, sorted, without repeats (use for "include" query entries). */
    public static List<String> ingredientTerms(String item) {
        return terms(ingredientNames(item));
    }

    private static List<String> terms(List<String> names) {
        TreeSet<String> t = new TreeSet<>();
        for (String n : names) for (String w : n.split(" ")) t.add(w);
        return List.copyOf(t);
    }

    static String fold(String text) {
        String s = Normalizer.normalize(text, Normalizer.Form.NFKD);
        s = MARKS.matcher(s).replaceAll("");
        s = s.replace('’', '\'').replace('‘', '\'').replace('–', '-').replace('—', '-')
             .replace('⁄', '/');
        return s.toLowerCase(java.util.Locale.ROOT);
    }

    private static List<String> names(String s) {
        List<String> parts = new ArrayList<>();
        boolean fixed = false;
        for (String f : FIXED) if (s.contains(f)) fixed = true;
        if (fixed) parts.add(s);
        else for (String p : SPLIT.split(s, -1)) parts.add(p.strip());
        String lastPart = parts.get(parts.size() - 1).strip();
        String[] last = lastPart.isEmpty() ? new String[0] : lastPart.split("\\s+");
        if (parts.size() > 1 && last.length > 1) {
            String head = last[last.length - 1];
            for (int i = 0; i < parts.size() - 1; i++) {
                String p = parts.get(i);
                if (MODIFIERS.contains(p) && !p.endsWith(head)) parts.set(i, p + " " + head);
            }
        }
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String p : parts) {
            String n = name(p);
            if (n != null) out.add(n);
        }
        return List.copyOf(out);
    }

    private static String name(String part) {
        List<String> words = new ArrayList<>();
        Matcher m = WORD.matcher(part);
        while (m.find()) {
            String w = SPELLING.getOrDefault(m.group(), m.group());
            if (w.length() > 1 && !w.chars().allMatch(Character::isDigit)) words.add(w);
        }
        Matcher of = OF.matcher(String.join(" ", words));
        if (of.matches()) {
            words = new ArrayList<>(List.of(of.group(2).split(" ")));
            words.add(of.group(1).equals("juice") ? "juice" : "zest");
        }
        List<String> kept = new ArrayList<>();
        for (String w : words) {
            String sw = singular(w);
            if (!DESCRIPTORS.contains(sw)) kept.add(sw);
        }
        while (kept.size() > 1 && AMOUNTS.contains(kept.get(0))) kept.remove(0);
        if (kept.isEmpty()) return null;
        if (kept.size() == 1 && AMOUNTS.contains(kept.get(0))
                && !Set.of("clove", "stick", "sprinkle").contains(kept.get(0))) return null;
        String s = String.join(" ", kept);
        return SYNONYMS.getOrDefault(s, s);
    }

    static String singular(String w) {
        if (IRREGULAR.containsKey(w)) return IRREGULAR.get(w);
        if (w.length() <= 3 || w.endsWith("ss") || w.endsWith("us") || w.endsWith("is")) return w;
        if (w.endsWith("ies")) return w.substring(0, w.length() - 3) + "y";
        for (String e : new String[] {"ches", "shes", "xes", "sses", "zes", "oes"})
            if (w.endsWith(e)) return w.substring(0, w.length() - 2);
        if (w.endsWith("s")) return w.substring(0, w.length() - 1);
        return w;
    }

    // Tables (generated from the course's reference normalizer; do not edit by hand).

    static final Set<String> AMOUNTS = Set.of(
            "bag", "bags", "bit", "block", "blocks", "bottle", "bottles", "box", "boxes", "bunch",
            "bunches", "c", "can", "cans", "carton", "cartons", "clove", "cloves", "container",
            "containers", "cube", "cubes", "cup", "cups", "dash", "dashes", "drop", "drops", "each",
            "envelope", "envelopes", "g", "gr", "gram", "grams", "handful", "handfuls", "head", "heads",
            "in", "inch", "jar", "jars", "kg", "l", "lb", "lbs", "liter", "liters", "ml", "ounce",
            "ounces", "oz", "ozs", "package", "packages", "packet", "packets", "pc", "pckg", "pcs",
            "piece", "pieces", "pinch", "pint", "pints", "pkg", "pkgs", "pound", "pounds", "pt", "qt",
            "quart", "quarts", "roll", "rolls", "slice", "slices", "splash", "sprig", "sprigs", "sprinkle",
            "stalk", "stalks", "stick", "sticks", "t", "tablespoon", "tablespoons", "tb", "tbl", "tbls",
            "tbs", "tbsp", "teaspoon", "teaspoons", "tsp", "tub", "tubs");

    static final Set<String> DESCRIPTORS = Set.of(
            "a", "about", "add", "additional", "amount", "an", "and", "approximately", "assorted",
            "beaten", "big", "boiling", "boneless", "canned", "chopped", "coarsely", "cold", "cooked",
            "cored", "crushed", "cubed", "desired", "diced", "divided", "drained", "dried", "dry", "extra",
            "few", "finely", "firmly", "four", "fresh", "freshly", "frozen", "garnish", "generous", "good",
            "grated", "halved", "heaped", "heaping", "heated", "hot", "jumbo", "large", "less", "level",
            "lg", "lightly", "little", "loosely", "lukewarm", "med", "medium", "melted", "minced", "more",
            "needed", "of", "optional", "or", "organic", "packed", "peeled", "pitted", "plus", "prepared",
            "quality", "quartered", "raw", "regular", "rinsed", "ripe", "room", "roughly", "same",
            "sauteed", "scant", "seeded", "serving", "shredded", "skinless", "sliced", "slivered", "sm",
            "small", "soft", "softened", "some", "strong", "taste", "temperature", "than", "thawed", "the",
            "thickly", "thinly", "three", "to", "trimmed", "two", "unbleached", "uncooked", "very", "warm",
            "well", "whole", "your");

    static final Set<String> MODIFIERS = Set.of(
            "apricot", "balsamic", "beef", "black", "brown", "canola", "cherry", "chicken", "cider",
            "coconut", "corn", "dark", "dijon", "grape", "green", "hot", "lemon", "light", "lime", "olive",
            "orange", "peach", "peanut", "purple", "raspberry", "red", "rice", "safflower", "sesame",
            "snap", "snow", "soy", "strawberry", "sunflower", "sweet", "tamari", "turkey", "veal",
            "vegetable", "white", "wine", "yellow");

    static final Map<String, String> ABBREVIATIONS = Map.ofEntries(
            Map.entry("bp", "baking powder"),
            Map.entry("bs", "baking soda"),
            Map.entry("evoo", "olive oil"));

    static final Map<String, String> SPELLING = Map.ofEntries(
            Map.entry("avocadoes", "avocados"),
            Map.entry("balck", "black"),
            Map.entry("catsup", "ketchup"),
            Map.entry("chile", "chili"),
            Map.entry("chilli", "chili"),
            Map.entry("cinn", "cinnamon"),
            Map.entry("confectioner", "confectioners"),
            Map.entry("linguini", "linguine"),
            Map.entry("linquini", "linguine"),
            Map.entry("mayo", "mayonnaise"),
            Map.entry("parve", "pareve"),
            Map.entry("reg", "regular"),
            Map.entry("soldium", "sodium"),
            Map.entry("spenda", "splenda"),
            Map.entry("sug", "sugar"),
            Map.entry("worcester", "worcestershire"),
            Map.entry("worchestershire", "worcestershire"),
            Map.entry("yoghurt", "yogurt"),
            Map.entry("zucchinis", "zucchini"),
            Map.entry("zuchini", "zucchini"),
            Map.entry("zuchinni", "zucchini"),
            Map.entry("zuchinnis", "zucchini"));

    static final Map<String, String> IRREGULAR = Map.ofEntries(
            Map.entry("asparagus", "asparagus"),
            Map.entry("bass", "bass"),
            Map.entry("brussels", "brussels"),
            Map.entry("chives", "chive"),
            Map.entry("citrus", "citrus"),
            Map.entry("cloves", "clove"),
            Map.entry("cookies", "cookie"),
            Map.entry("couscous", "couscous"),
            Map.entry("craisins", "craisin"),
            Map.entry("doritos", "dorito"),
            Map.entry("glass", "glass"),
            Map.entry("greens", "greens"),
            Map.entry("grits", "grits"),
            Map.entry("halves", "half"),
            Map.entry("hummus", "hummus"),
            Map.entry("leaves", "leaf"),
            Map.entry("lentils", "lentil"),
            Map.entry("loaves", "loaf"),
            Map.entry("mangoes", "mango"),
            Map.entry("molasses", "molasses"),
            Map.entry("noodles", "noodle"),
            Map.entry("oats", "oats"),
            Map.entry("olives", "olive"),
            Map.entry("peaches", "peach"),
            Map.entry("potatoes", "potato"),
            Map.entry("radishes", "radish"),
            Map.entry("series", "series"),
            Map.entry("swiss", "swiss"),
            Map.entry("tomatoes", "tomato"));

    static final Map<String, String> SYNONYMS = Map.ofEntries(
            Map.entry("all purpose flour", "flour"),
            Map.entry("allpurpose flour", "flour"),
            Map.entry("baking cocoa", "cocoa"),
            Map.entry("caster sugar", "sugar"),
            Map.entry("coarse salt", "salt"),
            Map.entry("cocoa powder", "cocoa"),
            Map.entry("confectioner sugar", "powdered sugar"),
            Map.entry("confectioners sugar", "powdered sugar"),
            Map.entry("dijon", "dijon mustard"),
            Map.entry("dijon style mustard", "dijon mustard"),
            Map.entry("extra virgin olive oil", "olive oil"),
            Map.entry("garbanzo", "chickpea"),
            Map.entry("garbanzo bean", "chickpea"),
            Map.entry("granulated sugar", "sugar"),
            Map.entry("icing sugar", "powdered sugar"),
            Map.entry("kosher salt", "salt"),
            Map.entry("pam", "cooking spray"),
            Map.entry("plain flour", "flour"),
            Map.entry("pure vanilla extract", "vanilla extract"),
            Map.entry("scallion", "green onion"),
            Map.entry("sea salt", "salt"),
            Map.entry("spring onion", "green onion"),
            Map.entry("table salt", "salt"),
            Map.entry("unsweetened cocoa", "cocoa"),
            Map.entry("unsweetened cocoa powder", "cocoa"),
            Map.entry("vanilla", "vanilla extract"),
            Map.entry("vegetable cooking spray", "cooking spray"),
            Map.entry("virgin olive oil", "olive oil"),
            Map.entry("white", "egg white"),
            Map.entry("white flour", "flour"),
            Map.entry("white sugar", "sugar"));
    static final List<String> FIXED = List.of("half and half", "sweet and sour", "macaroni and cheese", "salt and pepper seasoning");
}
