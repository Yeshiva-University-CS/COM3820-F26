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
                Map.entry("cup", List.of()));
        cases.forEach((item, names) -> assertEquals(names, Normalize.ingredientNames(item), item));
        assertEquals(List.of("canola", "oil", "olive"), Normalize.ingredientTerms("olive or canola oil"));
        assertEquals(List.of(), Normalize.ingredientNames((String) null));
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
        assertEquals(Set.of(Kashrut.MEAT), Kashrut.of(meat));
        assertEquals(Set.of(Kashrut.DAIRY, Kashrut.PAREVE), Kashrut.of(dairyAlt));
        assertEquals(Set.of(Kashrut.DAIRY), Kashrut.of(dairy));
        assertEquals(Set.of(Kashrut.DAIRY, Kashrut.PAREVE), Kashrut.of(optional));
        assertEquals(Set.of(Kashrut.PAREVE), Kashrut.of(pareve));
        assertEquals(Set.of(Kashrut.MEAT, Kashrut.DAIRY), Kashrut.of(both));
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
    void entries() {
        Recipe r = recipe("x", "Salads", "Green Salad", List.of(ing("2 cups romaine lettuce"), ing("olive or canola oil")),
                List.of("Toss the salad with the oil."));
        List<Entry> want = List.of(
                new Entry(Entry.Kind.NAME, "green", 4, 0),
                new Entry(Entry.Kind.NAME, "salad", 4, 0),
                new Entry(Entry.Kind.INGREDIENT, "canola", 4, 1),
                new Entry(Entry.Kind.INGREDIENT, "lettuce", 4, 0),
                new Entry(Entry.Kind.INGREDIENT, "oil", 4, 1),
                new Entry(Entry.Kind.INGREDIENT, "olive", 4, 1),
                new Entry(Entry.Kind.INGREDIENT, "romaine", 4, 0),
                new Entry(Entry.Kind.KEYWORD, "2", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "canola", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "cups", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "green", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "lettuce", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "oil", 4, 2),
                new Entry(Entry.Kind.KEYWORD, "olive", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "romaine", 4, 1),
                new Entry(Entry.Kind.KEYWORD, "salad", 4, 2),
                new Entry(Entry.Kind.KEYWORD, "toss", 4, 1));
        assertEquals(want, Index.entries(4, r));
    }

    @Test
    void entryOrder() {
        List<Entry> es = new ArrayList<>(List.of(
                new Entry(Entry.Kind.KEYWORD, "a", 0, 1),
                new Entry(Entry.Kind.NAME, "b", 0, 0),
                new Entry(Entry.Kind.INGREDIENT, "a", 2, 0),
                new Entry(Entry.Kind.INGREDIENT, "a", 1, 5),
                new Entry(Entry.Kind.INGREDIENT, "a", 1, 3)));
        Collections.sort(es);
        assertEquals(List.of(
                new Entry(Entry.Kind.NAME, "b", 0, 0),
                new Entry(Entry.Kind.INGREDIENT, "a", 1, 3),
                new Entry(Entry.Kind.INGREDIENT, "a", 1, 5),
                new Entry(Entry.Kind.INGREDIENT, "a", 2, 0),
                new Entry(Entry.Kind.KEYWORD, "a", 0, 1)), es);
    }

    @Test
    void dump(@TempDir Path dir) throws IOException {
        Recipe r0 = recipe("a", "Dairy", "Cheese Toast", List.of(ing("cheese")), List.of());
        Recipe r1 = recipe("b", "Fish", "Fish", List.of(ing("salmon")), List.of());
        List<Recipe> recipes = List.of(r0, r1);
        List<Entry> index = new ArrayList<>(Index.entries(0, r0));
        index.addAll(Index.entries(1, r1));
        Collections.sort(index);
        Path f = dir.resolve("index.txt");
        Dump.write(f, recipes, index);
        List<String> lines = Files.readAllLines(f);
        assertEquals("R\t0\ta\tDairy\tdairy", lines.get(0));
        assertEquals("R\t1\tb\tFish\tpareve", lines.get(1));
        assertEquals("N\tcheese\t0\t0", lines.get(2));
        assertEquals(2 + index.size(), lines.size());
        assertEquals(64, Dump.sha256(recipes, index).length());
        List<Entry> unsorted = new ArrayList<>(index);
        Collections.reverse(unsorted);
        assertThrows(IllegalArgumentException.class, () -> Dump.sha256(recipes, unsorted));
        List<Entry> repeated = new ArrayList<>(index);
        repeated.add(1, index.get(0));
        assertThrows(IllegalArgumentException.class, () -> Dump.sha256(recipes, repeated));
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
}
