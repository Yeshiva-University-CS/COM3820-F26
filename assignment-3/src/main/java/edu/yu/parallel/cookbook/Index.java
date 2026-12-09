package edu.yu.parallel.cookbook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The index entries of one recipe (given code). Pure: safe to call from any thread. */
public final class Index {
    private Index() { }

    /**
     * Every index entry of one whole recipe, sorted ({@link Entry#compareTo}): a NAME entry per
     * {@link Terms#nameTerms} word, an INGREDIENT entry per word of each line's
     * {@link Terms#ingredientTerms} (value: the line number), a KEYWORD entry per
     * {@link Terms#keywordTerms} word (value: its count). The full index is the sorted union of
     * these lists over all recipes.
     *
     * @param number the recipe's number ({@link Recipes#number})
     * @param recipe a whole recipe
     */
    public static List<Entry> entries(int number, Recipe recipe) {
        if (!recipe.isWhole()) throw new IllegalArgumentException(recipe.id() + " is a part; join it first");
        List<Entry> out = new ArrayList<>();
        for (String w : Terms.nameTerms(recipe)) out.add(new Entry(Entry.Kind.NAME, w, number, 0));
        List<Ingredient> ings = recipe.ingredients();
        for (int line = 0; line < ings.size(); line++)
            for (String w : Terms.ingredientTerms(ings.get(line)))
                out.add(new Entry(Entry.Kind.INGREDIENT, w, number, line));
        for (Map.Entry<String, Integer> e : Terms.keywordTerms(recipe).entrySet())
            out.add(new Entry(Entry.Kind.KEYWORD, e.getKey(), number, e.getValue()));
        Collections.sort(out);
        return out;
    }
}
