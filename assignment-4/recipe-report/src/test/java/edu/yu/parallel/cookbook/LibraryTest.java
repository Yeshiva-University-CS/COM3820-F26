package edu.yu.parallel.cookbook;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests of the given library on made-up recipes (no cookbook data). Expected names come from the reference normalizer. */
class LibraryTest {

    static Ingredient ing(String item) {
        return new Ingredient(item, null, null, item, null, null);
    }

    static Ingredient ing(String text, String item, String note) {
        return new Ingredient(text, null, null, item, note, null);
    }

    static Recipe recipe(String id, String section, String title, List<Ingredient> ings, List<String> steps) {
        return new Recipe(id, "cookbook1", 1, section, title, null, null, null, ings, steps, List.of(), List.of(), null);
    }

    static Recipe part(String id, int part, boolean last, String title, List<Ingredient> ings, List<String> steps) {
        return new Recipe(id, "cookbook1", part, "Soup", title, null, null, null, ings, steps, List.of(), List.of("t" + part),
                new Continuation(id, part, last));
    }

    @Test
    void tokenize() {
        assertEquals(List.of("bubbys", "creme", "brulee", "2", "ways"), Normalize.tokenize("Bubby's Crème-Brûlée, 2 ways!"));
        assertEquals(List.of(), Normalize.tokenize(null));
    }

    @Test
    void ingredientNames() {
        Map<String, List<String>> cases = Map.ofEntries(
                Map.entry("butter or margarine", List.of("butter", "margarine")),
                Map.entry("olive or canola oil", List.of("olive oil", "canola oil")),
                Map.entry("juice of 1 lemon", List.of("lemon juice")),
                Map.entry("Large Eggs", List.of("egg")),
                Map.entry("2 cups chopped fresh scallions", List.of("green onion")),
                Map.entry("half and half", List.of("half half")),
                Map.entry("confectioners' sugar", List.of("powdered sugar")),
                Map.entry("tomatoes, diced", List.of("tomato")),
                Map.entry("red and green peppers", List.of("red pepper", "green pepper")),
                Map.entry("EVOO", List.of("olive oil")),
                Map.entry("Crème fraîche", List.of("creme fraiche")),
                Map.entry("salt & pepper", List.of("salt", "pepper")),
                Map.entry("chicken thigh or breasts", List.of("chicken thigh", "breast")),
                Map.entry("1 (16 oz.) can tomato sauce", List.of("tomato sauce")),
                Map.entry("red or yellow or green peppers", List.of("red pepper", "yellow pepper", "green pepper")),
                Map.entry("lemon extract or lemon juice", List.of("lemon extract", "lemon juice")),
                Map.entry("cup", List.of()));
        cases.forEach((item, names) -> assertEquals(names, Normalize.ingredientNames(item), item));
        assertEquals(List.of("canola", "oil", "olive"), Normalize.ingredientTerms("olive or canola oil"));
        assertEquals(List.of(), Normalize.ingredientNames((String) null));
    }

    /** Every name of the recipes, resolved to a food of class MEAT, DAIRY or PAREVE (pareve unless listed). */
    static Map<String, Food> foods(Set<String> meat, Set<String> dairy, Recipe... rs) {
        Map<String, Food> out = new HashMap<>();
        for (Recipe r : rs)
            for (Ingredient i : r.ingredients())
                for (String n : i.names())
                    out.put(n, new Food(n, meat.contains(n) ? Kashrut.MEAT : dairy.contains(n) ? Kashrut.DAIRY : Kashrut.PAREVE,
                            FoodGroup.OTHER, Set.of(), null));
        return out;
    }

    @Test
    void kashrut() {
        Recipe meat = recipe("a", "Meat", "x", List.of(ing("2 lb brisket"), ing("onion")), List.of());
        Recipe dairyAlt = recipe("b", "Dairy", "x", List.of(ing("butter or margarine"), ing("flour")), List.of());
        Recipe dairy = recipe("c", "Dairy", "x", List.of(ing("butter"), ing("milk or soy milk")), List.of());
        Recipe optional = recipe("d", "Soup", "x",
                List.of(ing("grated cheese (optional)", "grated cheese", null), ing("lentils")), List.of());
        Recipe pareve = recipe("e", "Fish", "x", List.of(ing("salmon fillet"), ing("eggs")), List.of());
        Recipe both = recipe("f", "Meat", "x", List.of(ing("chicken"), ing("butter")), List.of());
        Map<String, Food> f = foods(Set.of("brisket", "chicken"), Set.of("butter", "milk", "cheese", "grated cheese"),
                meat, dairyAlt, dairy, optional, pareve, both);
        assertEquals(Set.of(Kashrut.MEAT), Kashrut.of(meat, f));
        assertEquals(Set.of(Kashrut.DAIRY, Kashrut.PAREVE), Kashrut.of(dairyAlt, f));
        assertEquals(Set.of(Kashrut.DAIRY), Kashrut.of(dairy, f));
        assertEquals(Set.of(Kashrut.DAIRY, Kashrut.PAREVE), Kashrut.of(optional, f));
        assertEquals(Set.of(Kashrut.PAREVE), Kashrut.of(pareve, f));
        assertEquals(Set.of(Kashrut.MEAT, Kashrut.DAIRY), Kashrut.of(both, f));
        Map<String, Food> missing = new HashMap<>(f);
        missing.remove("onion");
        assertEquals(Set.of(Kashrut.UNKNOWN), Kashrut.of(meat, missing));
        Map<String, Food> redirect = new HashMap<>(f);
        redirect.put("onion", new Food("onion", null, null, Set.of(), "yellow onion"));
        assertThrows(IllegalArgumentException.class, () -> Kashrut.of(meat, redirect));
    }

    @Test
    void parse() {
        String json = "[{\"id\":\"cookbook1/page-005#1\",\"pdf\":\"cookbook1\",\"page\":5,\"section\":\"Soup\","
                + "\"title\":\"Pea Soup\",\"source\":null,\"servings\":\"6\",\"times\":null,"
                + "\"ingredients\":[{\"text\":\"1 lb split peas\",\"quantity\":\"1\",\"unit\":\"lb\",\"item\":\"split peas\","
                + "\"note\":null,\"group\":null}],\"steps\":[\"Cook.\"],\"notes\":[],\"tags\":[\"soup\"],"
                + "\"continuation\":{\"id\":\"cookbook1/page-005#1\",\"part\":1,\"last\":false}}]";
        Recipe r = Recipes.parse(json).get(0);
        assertEquals("Pea Soup", r.title());
        assertEquals(List.of("split pea"), r.ingredients().get(0).names());
        assertEquals(new Continuation("cookbook1/page-005#1", 1, false), r.continuation());
        assertEquals(List.of(), Recipes.parse("[]"));
        assertThrows(IllegalArgumentException.class, () -> Recipes.parse("{}"));
        assertThrows(IllegalArgumentException.class, () -> Recipes.parse("[{\"id\":\"x\"}]"));
    }

    @Test
    void join() {
        Recipe p1 = part("cookbook1/page-007#2", 1, false, "Stew", List.of(ing("beef")), List.of("Brown."));
        Recipe p2 = part("cookbook1/page-007#2", 2, false, "Stew (cont.)", List.of(ing("carrots")), List.of("Simmer."));
        Recipe p3 = part("cookbook1/page-007#2", 3, true, "", List.of(), List.of("Serve."));
        Recipe whole = Recipes.join(List.of(p3, p1, p2));
        assertEquals("Stew", whole.title());
        assertEquals(1, whole.page());
        assertEquals(List.of(ing("beef"), ing("carrots")), whole.ingredients());
        assertEquals(List.of("Brown.", "Simmer.", "Serve."), whole.steps());
        assertEquals(List.of("t1", "t2", "t3"), whole.tags());
        assertTrue(whole.isWhole());
        assertThrows(IllegalArgumentException.class, () -> Recipes.join(List.of(p1, p3)));  // part 2 missing
        assertThrows(IllegalArgumentException.class, () -> Recipes.join(List.of(p1, p2)));  // no last part
    }

    @Test
    void numberSortsById() {
        Recipe b = recipe("cookbook2/page-001#1", "Fish", "B", List.of(), List.of());
        Recipe a = recipe("cookbook1/page-100#1", "Fish", "A", List.of(), List.of());
        Recipe c = recipe("cookbook1/page-100#2", "Fish", "C", List.of(), List.of());
        assertEquals(List.of(a, c, b), Recipes.number(List.of(b, c, a)));
        assertThrows(IllegalArgumentException.class, () -> Recipes.number(List.of(a, a)));
    }

    @Test
    void handoff(@TempDir Path dir) throws IOException {
        String recipe = "{\"id\":\"cookbook1/page-001#1\",\"pdf\":\"cookbook1\",\"page\":1,\"section\":\"Fish\","
                + "\"title\":\"Baked Fish\",\"source\":null,\"servings\":null,\"times\":null,"
                + "\"ingredients\":[{\"text\":\"1 lb salmon\",\"quantity\":\"1\",\"unit\":\"lb\",\"item\":\"salmon\","
                + "\"note\":null,\"group\":null}],\"steps\":[\"Bake.\"],\"notes\":[],\"tags\":[],\"continuation\":null}";
        String json = "{\"format\":1,\"documents\":[\"cookbook1\"],"
                + "\"pages\":[{\"doc\":\"cookbook1\",\"page\":1,\"recipes\":[" + recipe + "]},"
                + "{\"doc\":\"cookbook1\",\"page\":2,\"recipes\":[]}],"
                + "\"unknown_pages\":[{\"doc\":\"cookbook1\",\"page\":3}],"
                + "\"foods\":{\"salmon\":{\"kashrut\":\"pareve\",\"group\":\"FISH\",\"allergens\":[\"FISH\"],\"redirect\":null},"
                + "\"lox\":{\"kashrut\":null,\"group\":null,\"allergens\":[],\"redirect\":\"salmon\"}}}";
        Path f = dir.resolve("handoff.json");
        Files.writeString(f, json);
        Handoff h = Handoff.read(f);
        assertEquals(List.of("cookbook1"), h.documents());
        assertEquals(2, h.pages().size());
        assertEquals(List.of(new Handoff.Page("cookbook1", 3, List.of())), h.unknownPages());
        assertEquals(1, h.recipeObjects().size());
        assertEquals("Baked Fish", h.recipeObjects().get(0).title());
        assertEquals(new Food("salmon", Kashrut.PAREVE, FoodGroup.FISH, Set.of(Allergen.FISH), null), h.foods().get("salmon"));
        assertTrue(h.foods().get("lox").isRedirect());
        assertEquals("salmon", h.foods().get("lox").redirect());
        Files.writeString(f, json.replace("\"format\":1", "\"format\":2"));
        assertThrows(IllegalArgumentException.class, () -> Handoff.read(f));
    }

    @Test
    void report(@TempDir Path dir) throws IOException {
        Report r = new Report(10, 8,
                Map.of("Fish", Map.of(Kashrut.PAREVE, 2L), "Dairy", Map.of(Kashrut.DAIRY, 1L, Kashrut.PAREVE, 1L)),
                List.of(new Report.FoodCount("salt", 3), new Report.FoodCount("egg", 2), new Report.FoodCount("oil", 2)),
                Map.of(Allergen.FISH, Map.of("Dairy", 1L)),
                Map.of("Fish", Map.of(FoodGroup.FISH, 2L)),
                List.of(new Report.PairCount("egg", "salt", 2), new Report.PairCount("oil", "salt", 2)),
                Map.of("Fish", new Report.Extremes("b", "c"), "Dairy", new Report.Extremes("a", "a")),
                List.of("a", "c"));
        Path f = dir.resolve("report.txt");
        Report.write(f, r);
        List<String> lines = Files.readAllLines(f);
        int k = Category.ALL.size() * Kashrut.values().length, a = Allergen.values().length * Category.ALL.size();
        int g = Category.ALL.size() * FoodGroup.values().length;
        assertEquals(1 + k + 3 + a + g + 2 + 2 + 2, lines.size());
        assertEquals("names\t10\t8", lines.get(0));
        assertTrue(lines.contains("K\tDairy\tdairy\t1"));
        assertTrue(lines.contains("K\tSoup\tmeat\t0"));
        assertTrue(lines.contains("T\t1\tsalt\t3"));
        assertTrue(lines.contains("T\t2\tegg\t2"));
        assertTrue(lines.contains("A\tFISH\tDairy\t1"));
        assertTrue(lines.contains("A\tEGG\tDairy\t0"));
        assertTrue(lines.contains("G\tFish\tFISH\t2"));
        assertTrue(lines.contains("P\t2\toil\tsalt\t2"));
        assertEquals(List.of("E\tDairy\ta\ta", "E\tFish\tb\tc", "S\ta", "S\tc"), lines.subList(lines.size() - 4, lines.size()));
        assertEquals(64, Report.sha256(r).length());
        // Same contents with explicit zeros and other map types: same hash.
        Report same = new Report(10, 8,
                new HashMap<>(Map.of("Fish", Map.of(Kashrut.PAREVE, 2L, Kashrut.MEAT, 0L),
                        "Dairy", Map.of(Kashrut.DAIRY, 1L, Kashrut.PAREVE, 1L))),
                r.topFoods(), Map.of(Allergen.FISH, Map.of("Dairy", 1L, "Fish", 0L)), r.groupsByCategory(), r.topPairs(),
                r.extremes(), r.pareveNutFree());
        assertEquals(Report.sha256(r), Report.sha256(same));
        Report badOrder = new Report(10, 8, Map.of(), List.of(new Report.FoodCount("egg", 2), new Report.FoodCount("salt", 3)),
                Map.of(), Map.of(), List.of(), Map.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> Report.sha256(badOrder));
        Report badPair = new Report(10, 8, Map.of(), List.of(), Map.of(), Map.of(),
                List.of(new Report.PairCount("salt", "egg", 2)), Map.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> Report.sha256(badPair));
        Report badCategory = new Report(10, 8, Map.of("Desserts", Map.of()), List.of(), Map.of(), Map.of(), List.of(),
                Map.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> Report.sha256(badCategory));
    }

    @Test
    void similarity() {
        assertEquals(3, Similarity.distance("kitten", "sitting"));
        assertTrue(Similarity.isDuplicate("abcdefghij", "abcdefgxyz"));   // 3 <= 4
        assertFalse(Similarity.isDuplicate("abcdefghij", "abcdexyzwv"));  // 5 > 4
        assertFalse(Similarity.isDuplicate("abcdefghij", "abc"));         // length rule
        Recipe r = recipe("x", "Soup", "T", List.of(ing("2 Eggs", "eggs", null)), List.of("Beat well."));
        assertEquals("2 eggs beat well", Similarity.canonicalText(r));
    }

    @Test
    void peakMemoryIsPositiveAndGrows() {
        long before = Memory.peakBytes();
        assertTrue(before > 1_000_000, "peak " + before);
        byte[] block = new byte[300_000_000];
        for (int k = 0; k < block.length; k += 4096) block[k] = 1;  // touch every page
        assertTrue(Memory.peakBytes() > before + 200_000_000, "peak after " + Memory.peakBytes());
        assertEquals(1, block[4096]);
    }
}
