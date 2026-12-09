package edu.yu.parallel.cookbook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/** The words a recipe is indexed under (given code). Pure: safe to call from any thread. */
public final class Terms {
    private Terms() { }

    /** Words never used as keywords (neither in recipes nor in queries). */
    public static final Set<String> STOP_WORDS = Set.of(
            "a", "about", "after", "all", "also", "an", "and", "any", "are", "as", "at", "be", "been", "before",
            "but", "by", "can", "each", "for", "from", "has", "have", "if", "in", "into", "is", "it", "its", "may",
            "more", "most", "must", "no", "not", "of", "on", "or", "other", "over", "so", "some", "such", "than",
            "that", "the", "their", "them", "then", "there", "these", "they", "this", "those", "through", "to",
            "too", "until", "up", "very", "was", "we", "well", "when", "where", "which", "while", "will", "with",
            "without", "you", "your");

    /** The title's words ({@link Normalize#tokenize}), sorted, without repeats. */
    public static List<String> nameTerms(Recipe recipe) {
        return List.copyOf(new TreeSet<>(Normalize.tokenize(recipe.title())));
    }

    /** The words of one ingredient line's names, sorted, without repeats ({@link Normalize#ingredientTerms}). */
    public static List<String> ingredientTerms(Ingredient ing) {
        return Normalize.ingredientTerms(ing);
    }

    /**
     * Keyword words and how often each occurs: {@link Normalize#tokenize} of the title, every
     * ingredient line's printed text, the steps, the notes and the tags, without
     * {@link #STOP_WORDS}. Sorted by word; unmodifiable.
     */
    public static SortedMap<String, Integer> keywordTerms(Recipe recipe) {
        List<String> texts = new ArrayList<>();
        texts.add(recipe.title());
        for (Ingredient i : recipe.ingredients()) texts.add(i.text());
        texts.addAll(recipe.steps());
        texts.addAll(recipe.notes());
        texts.addAll(recipe.tags());
        TreeMap<String, Integer> counts = new TreeMap<>();
        for (String t : texts)
            for (String w : Normalize.tokenize(t))
                if (!STOP_WORDS.contains(w)) counts.merge(w, 1, Integer::sum);
        return Collections.unmodifiableSortedMap(counts);
    }
}
