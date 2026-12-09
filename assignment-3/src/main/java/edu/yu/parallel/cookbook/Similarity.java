package edu.yu.parallel.cookbook;

import java.util.ArrayList;
import java.util.List;

/**
 * Near-duplicate test for recipes (given code). Pure: safe to call from any thread.
 *
 * <p>Two recipes are duplicates when the edit (Levenshtein) distance between their canonical texts
 * is at most 0.4 times the longer text's length, tested in integers: {@code 10 * d <= 4 * max}.
 */
public final class Similarity {
    private Similarity() { }

    /** The ingredient lines' printed text, then the steps, as tokenized words joined by single spaces. */
    public static String canonicalText(Recipe recipe) {
        List<String> parts = new ArrayList<>();
        for (Ingredient i : recipe.ingredients()) parts.add(i.text() == null ? "" : i.text());
        parts.addAll(recipe.steps());
        return String.join(" ", Normalize.tokenize(String.join(" ", parts)));
    }

    /** True if two canonical texts are near-duplicates. */
    public static boolean isDuplicate(String a, String b) {
        int max = Math.max(a.length(), b.length()), min = Math.min(a.length(), b.length());
        if (10 * (max - min) > 4 * max) return false;  // the distance is at least max - min
        return 10 * distance(a, b) <= 4 * max;
    }

    /** Levenshtein distance between two strings (insert, delete, substitute; each costs 1). */
    public static int distance(String a, String b) {
        int m = a.length(), n = b.length();
        int[] prev = new int[n + 1], cur = new int[n + 1];
        for (int j = 0; j <= n; j++) prev[j] = j;
        for (int i = 1; i <= m; i++) {
            cur[0] = i;
            char c = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int s = prev[j - 1] + (c == b.charAt(j - 1) ? 0 : 1);
                cur[j] = Math.min(s, Math.min(prev[j] + 1, cur[j - 1] + 1));
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[n];
    }
}
