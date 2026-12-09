package edu.yu.parallel.cookbook;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Parsing, joining and numbering recipes (given code). Stateless: safe to call from any thread. */
public final class Recipes {
    private Recipes() { }

    private static final Set<String> RECIPE_KEYS = Set.of("id", "pdf", "page", "section", "title", "source",
            "servings", "times", "ingredients", "steps", "notes", "tags", "continuation");
    private static final Set<String> INGREDIENT_KEYS = Set.of("text", "quantity", "unit", "item", "note", "group");

    /**
     * Parses what the page service returns for one page: a JSON list of recipe objects, possibly empty.
     *
     * @throws IllegalArgumentException if the text is not such a list or an object has missing or extra keys
     */
    public static List<Recipe> parse(String json) {
        JSONArray a;
        try {
            a = new JSONArray(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("expected a JSON list of recipe objects", e);
        }
        List<Recipe> out = new ArrayList<>(a.length());
        for (int i = 0; i < a.length(); i++) out.add(recipe(a.getJSONObject(i)));
        return out;
    }

    private static Recipe recipe(JSONObject o) {
        if (!o.keySet().equals(RECIPE_KEYS))
            throw new IllegalArgumentException("recipe keys " + o.keySet() + " differ from " + RECIPE_KEYS);
        List<Ingredient> ings = new ArrayList<>();
        JSONArray ia = o.getJSONArray("ingredients");
        for (int i = 0; i < ia.length(); i++) {
            JSONObject x = ia.getJSONObject(i);
            if (!x.keySet().equals(INGREDIENT_KEYS))
                throw new IllegalArgumentException("ingredient keys " + x.keySet() + " differ from " + INGREDIENT_KEYS);
            ings.add(new Ingredient(str(x, "text"), str(x, "quantity"), str(x, "unit"), str(x, "item"),
                    str(x, "note"), str(x, "group")));
        }
        Continuation c = null;
        if (!o.isNull("continuation")) {
            JSONObject x = o.getJSONObject("continuation");
            c = new Continuation(x.getString("id"), x.getInt("part"), x.getBoolean("last"));
        }
        return new Recipe(o.getString("id"), o.getString("pdf"), o.getInt("page"), str(o, "section"),
                o.getString("title"), str(o, "source"), str(o, "servings"), str(o, "times"), ings,
                strings(o, "steps"), strings(o, "notes"), strings(o, "tags"), c);
    }

    private static String str(JSONObject o, String k) {
        return o.isNull(k) ? null : o.getString(k);
    }

    private static List<String> strings(JSONObject o, String k) {
        JSONArray a = o.getJSONArray(k);
        List<String> out = new ArrayList<>(a.length());
        for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        return out;
    }

    /**
     * Joins all parts of one multi-page recipe into a whole recipe. The parts may be given in any
     * order; they must be parts 1..n of one id, with only part n marked last. The result has part
     * 1's id, pdf, page, section, title, source, servings and times; the ingredients, steps and
     * notes of the parts concatenated in part order; the tags of all parts without repeats, in
     * first-seen order; no continuation.
     *
     * @throws IllegalArgumentException if the parts are not exactly one complete recipe
     */
    public static Recipe join(List<Recipe> parts) {
        if (parts.isEmpty()) throw new IllegalArgumentException("no parts");
        List<Recipe> ps = new ArrayList<>(parts);
        for (Recipe p : ps)
            if (p.continuation() == null) throw new IllegalArgumentException(p.id() + " is not a part");
        ps.sort(Comparator.comparingInt(p -> p.continuation().part()));
        String id = ps.get(0).id();
        for (int i = 0; i < ps.size(); i++) {
            Continuation c = ps.get(i).continuation();
            if (!ps.get(i).id().equals(id) || !c.id().equals(id))
                throw new IllegalArgumentException("parts of different recipes: " + id + ", " + ps.get(i).id());
            if (c.part() != i + 1 || c.last() != (i == ps.size() - 1))
                throw new IllegalArgumentException(id + ": parts are not 1.." + ps.size() + " with the last marked");
        }
        List<Ingredient> ings = new ArrayList<>();
        List<String> steps = new ArrayList<>(), notes = new ArrayList<>();
        LinkedHashSet<String> tags = new LinkedHashSet<>();
        for (Recipe p : ps) {
            ings.addAll(p.ingredients());
            steps.addAll(p.steps());
            notes.addAll(p.notes());
            tags.addAll(p.tags());
        }
        Recipe f = ps.get(0);
        return new Recipe(id, f.pdf(), f.page(), f.section(), f.title(), f.source(), f.servings(), f.times(),
                ings, steps, notes, new ArrayList<>(tags), null);
    }

    /**
     * The recipe numbering every index uses: whole recipes sorted by id (String order); a recipe's
     * number is its position in the returned list, from 0.
     *
     * @throws IllegalArgumentException if a recipe is a part, or two recipes share an id
     */
    public static List<Recipe> number(java.util.Collection<Recipe> whole) {
        List<Recipe> out = new ArrayList<>(whole);
        for (Recipe r : out)
            if (!r.isWhole()) throw new IllegalArgumentException(r.id() + " is a part; join it first");
        out.sort(Comparator.comparing(Recipe::id));
        for (int i = 1; i < out.size(); i++)
            if (out.get(i).id().equals(out.get(i - 1).id()))
                throw new IllegalArgumentException("duplicate id " + out.get(i).id());
        return List.copyOf(out);
    }
}
