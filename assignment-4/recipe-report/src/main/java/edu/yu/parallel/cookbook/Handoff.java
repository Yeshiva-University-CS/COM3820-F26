package edu.yu.parallel.cookbook;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The hand-off file that part A (the Python ingest) writes and part B reads (given code). JSON,
 * UTF-8:
 *
 * <pre>
 * {"format": 1,
 *  "documents": ["cookbook1", "cookbook2"],
 *  "pages": [{"doc": "cookbook1", "page": 1, "recipes": [recipe objects]}, ...],
 *  "unknown_pages": [{"doc": ..., "page": ...}, ...],
 *  "foods": {"salt": {"kashrut": "pareve", "group": "SEASONING", "allergens": [], "redirect": null}, ...}}
 * </pre>
 *
 * @param documents    the documents ingested, in order
 * @param pages        every page, in document and page order, with the recipe objects on it (whole
 *                     recipes and parts of multi-page recipes, as the page service returned them)
 * @param unknownPages pages the page service did not know (none for the real cookbooks)
 * @param foods        every name the food service answered: a food, or a redirect to another
 *                     name ({@link Food#redirect}); a name never answered is absent
 */
public record Handoff(List<String> documents, List<Page> pages, List<Page> unknownPages, Map<String, Food> foods) {

    /** One page and the recipe objects on it (empty for an unknown page). */
    public record Page(String doc, int page, List<Recipe> recipes) { }

    public Handoff {
        documents = List.copyOf(documents);
        pages = List.copyOf(pages);
        unknownPages = List.copyOf(unknownPages);
        foods = Collections.unmodifiableMap(new LinkedHashMap<>(foods));
    }

    /** Every recipe object of every page, in page order. */
    public List<Recipe> recipeObjects() {
        List<Recipe> out = new ArrayList<>();
        for (Page p : pages) out.addAll(p.recipes());
        return out;
    }

    /** Reads a hand-off file. */
    public static Handoff read(Path file) throws IOException {
        JSONObject data = new JSONObject(Files.readString(file, StandardCharsets.UTF_8));
        if (data.getInt("format") != 1) throw new IllegalArgumentException(file + ": unsupported hand-off format");
        List<String> docs = new ArrayList<>();
        for (Object d : data.getJSONArray("documents")) docs.add((String) d);
        List<Page> pages = new ArrayList<>();
        JSONArray ps = data.getJSONArray("pages");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.getJSONObject(i);
            pages.add(new Page(p.getString("doc"), p.getInt("page"), Recipes.parse(p.getJSONArray("recipes").toString())));
        }
        List<Page> unknown = new ArrayList<>();
        JSONArray us = data.getJSONArray("unknown_pages");
        for (int i = 0; i < us.length(); i++) {
            JSONObject u = us.getJSONObject(i);
            unknown.add(new Page(u.getString("doc"), u.getInt("page"), List.of()));
        }
        Map<String, Food> foods = new LinkedHashMap<>();
        JSONObject fs = data.getJSONObject("foods");
        for (String name : fs.keySet().stream().sorted().toList()) foods.put(name, food(name, fs.getJSONObject(name)));
        return new Handoff(docs, pages, unknown, foods);
    }

    static Food food(String name, JSONObject o) {
        if (!o.isNull("redirect")) return new Food(name, null, null, EnumSet.noneOf(Allergen.class), o.getString("redirect"));
        EnumSet<Allergen> allergens = EnumSet.noneOf(Allergen.class);
        for (Object a : o.getJSONArray("allergens")) allergens.add(Allergen.valueOf((String) a));
        return new Food(name, Kashrut.valueOf(o.getString("kashrut").toUpperCase(Locale.ROOT)),
                FoodGroup.valueOf(o.getString("group")), allergens, null);
    }
}
