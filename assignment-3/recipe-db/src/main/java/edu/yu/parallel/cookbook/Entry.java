package edu.yu.parallel.cookbook;

/**
 * One entry of the recipe index (given code). The index is the sorted list of all entries of all
 * recipes, in the order of {@link #compareTo}: kind, then word, then recipe number, then value.
 *
 * <ul>
 *   <li>{@link Kind#NAME}: the recipe's title has this word; value 0.</li>
 *   <li>{@link Kind#INGREDIENT}: ingredient line number {@code value} (from 0, in the whole
 *       recipe) has this word in its names.</li>
 *   <li>{@link Kind#KEYWORD}: the word occurs {@code value} times in the recipe's keyword text.</li>
 * </ul>
 *
 * @param kind   what the word indexes
 * @param word   the word
 * @param recipe the recipe number ({@link Recipes#number})
 * @param value  0, the line number, or the count, by kind
 */
public record Entry(Kind kind, String word, int recipe, int value) implements Comparable<Entry> {
    /** Entry kinds, in index order. */
    public enum Kind {
        NAME('N'), INGREDIENT('I'), KEYWORD('K');

        /** One-letter code used in the dump. */
        public final char code;

        Kind(char code) {
            this.code = code;
        }
    }

    @Override
    public int compareTo(Entry o) {
        int c = kind.compareTo(o.kind);
        if (c != 0) return c;
        c = word.compareTo(o.word);
        if (c != 0) return c;
        c = Integer.compare(recipe, o.recipe);
        return c != 0 ? c : Integer.compare(value, o.value);
    }
}
