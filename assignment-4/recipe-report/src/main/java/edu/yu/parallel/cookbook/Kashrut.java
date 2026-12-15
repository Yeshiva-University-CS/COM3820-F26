package edu.yu.parallel.cookbook;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Kashrut class of a food or a recipe (given code). Pure: safe to call from any thread.
 *
 * <p>Every food has one class ({@link Food#kashrut}): MEAT, DAIRY or PAREVE. A recipe's classes
 * come from the foods of its ingredient lines:
 * <ul>
 *   <li>A line's classes are the classes of the foods its names ({@link Ingredient#names})
 *       resolve to.</li>
 *   <li>A line has a pareve alternative when its item names alternatives (the word "or", or "/")
 *       and one of them is pareve ("butter or margarine"), or when the line is optional
 *       ("optional" or "if desired" in its text or note).</li>
 *   <li>The recipe is MEAT if any line is meat, DAIRY if any line is dairy (both if both),
 *       otherwise PAREVE.</li>
 *   <li>If every meat or dairy line has a pareve alternative, the recipe is also PAREVE.</li>
 *   <li>If any name of the recipe is not resolved, the recipe's class is UNKNOWN alone.</li>
 * </ul>
 */
public enum Kashrut {
    MEAT, DAIRY, PAREVE, UNKNOWN;

    /** Lowercase name: "meat", "dairy", "pareve", "unknown". */
    public String label() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * The recipe's classes: one or two of MEAT, DAIRY, PAREVE, or UNKNOWN alone (unmodifiable).
     *
     * @param recipe a recipe
     * @param foods  the food each resolved name stands for, after following redirects (a map
     *               from canonical name to a {@link Food} that is not a redirect); a name of the
     *               recipe missing from the map is unresolved
     * @throws IllegalArgumentException if a value of the map is a redirect
     */
    public static Set<Kashrut> of(Recipe recipe, Map<String, Food> foods) {
        EnumSet<Kashrut> base = EnumSet.noneOf(Kashrut.class);
        boolean allHaveAlternative = true;
        for (Ingredient ing : recipe.ingredients()) {
            EnumSet<Kashrut> classes = EnumSet.noneOf(Kashrut.class);
            for (String n : ing.names()) {
                Food f = foods.get(n);
                if (f == null) return Collections.unmodifiableSet(EnumSet.of(UNKNOWN));
                if (f.isRedirect()) throw new IllegalArgumentException(n + " maps to a redirect; follow it first");
                classes.add(f.kashrut());
            }
            EnumSet<Kashrut> found = EnumSet.copyOf(classes);
            found.retainAll(EnumSet.of(MEAT, DAIRY));
            if (found.isEmpty()) continue;
            base.addAll(found);
            allHaveAlternative &= hasAlternative(ing, classes);
        }
        if (base.isEmpty()) return Collections.unmodifiableSet(EnumSet.of(PAREVE));
        if (allHaveAlternative) base.add(PAREVE);
        return Collections.unmodifiableSet(base);
    }

    private static final Pattern ALTERNATIVE = Pattern.compile("\\bor\\b|/",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern OPTIONAL = Pattern.compile("\\boptional\\b|\\bif desired\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CHARACTER_CLASS);

    private static boolean hasAlternative(Ingredient ing, Set<Kashrut> classes) {
        String item = ing.item() != null && !ing.item().isEmpty() ? ing.item() : (ing.text() == null ? "" : ing.text());
        String text = (ing.text() == null ? "" : ing.text()) + " " + (ing.note() == null ? "" : ing.note());
        return (classes.contains(PAREVE) && ALTERNATIVE.matcher(item).find()) || OPTIONAL.matcher(text).find();
    }
}
