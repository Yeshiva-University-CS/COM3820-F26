package edu.yu.parallel.cookbook;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Kashrut class of a recipe (given code). Pure: safe to call from any thread.
 *
 * <p>Every canonical ingredient name ({@link Normalize#ingredientNames}) has one class: the names
 * in {@code MEAT_NAMES} are meat, those in {@code DAIRY_NAMES} dairy, every other name pareve (fish
 * and eggs included).
 *
 * <ul>
 *   <li>A line's classes are the classes of its names.</li>
 *   <li>A line has a pareve alternative when its item names alternatives (the word "or", or "/")
 *       and one of them is pareve ("butter or margarine"), or when the line is optional
 *       ("optional" or "if desired" in its text or note).</li>
 *   <li>The recipe is MEAT if any line is meat, DAIRY if any line is dairy (both if both),
 *       otherwise PAREVE.</li>
 *   <li>If every meat or dairy line has a pareve alternative, the recipe is also PAREVE.</li>
 * </ul>
 * A query for a class matches a recipe when the class is in {@link #of}'s result.
 */
public enum Kashrut {
    MEAT, DAIRY, PAREVE;

    /** Lowercase name: "meat", "dairy", "pareve". */
    public String label() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    /** The recipe's classes: one or two of MEAT, DAIRY, PAREVE (unmodifiable). */
    public static Set<Kashrut> of(Recipe recipe) {
        EnumSet<Kashrut> base = EnumSet.noneOf(Kashrut.class);
        boolean allHaveAlternative = true;
        for (Ingredient ing : recipe.ingredients()) {
            EnumSet<Kashrut> classes = EnumSet.noneOf(Kashrut.class);
            for (String n : Normalize.ingredientNames(ing)) classes.add(of(n));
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

    /** MEAT, DAIRY or PAREVE for one canonical ingredient name. */
    public static Kashrut of(String name) {
        if (MEAT_NAMES.contains(name)) return MEAT;
        if (DAIRY_NAMES.contains(name)) return DAIRY;
        return PAREVE;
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

    // Tables (generated from the course's reference table; do not edit by hand).

    static final Set<String> MEAT_NAMES = Set.of(
            "beef broth", "beef chuck roast", "beef shoulder roast", "beef stew meat", "bone", "breast",
            "brisket", "chicken", "chicken breast", "chicken breast half", "chicken broth",
            "chicken cutlet", "chicken part", "chicken piece", "chicken soup", "chicken stock",
            "chicken thigh", "chicken wing", "condensed beef broth", "corned beef", "cornish hen",
            "cutlet", "dark meat chicken cutlet", "deli meat", "empire chicken broth", "flanken",
            "flanken roast", "grilled chicken breast", "ground beef", "ground dark chicken", "ground meat",
            "ground turkey", "light turkey", "low sodium chicken stock", "meat", "meat bone",
            "mexican turkey", "minute roast", "oyster steak", "pastrami", "pickled corned beef",
            "rib eye steak", "roast", "salami", "second", "silver tip roast", "smoked turkey", "spare rib",
            "steak", "turkey breast", "veal breast", "veal brisket");

    static final Set<String> DAIRY_NAMES = Set.of(
            "butter", "caramel", "caramel chip", "caramel sauce", "cheddar", "cheddar cheese", "cheese",
            "cheese blintz", "cheese choice", "cottage cheese", "cream cheese", "cream cheese frosting",
            "crumbled goat cheese", "duncan hine moist deluxe butter recipe fudge cake mix",
            "evaporated milk", "farmer cheese", "fat free cream cheese", "fat free milk", "feta cheese",
            "half half", "heavy cream", "heavy whipping cream", "land olake butter", "milk",
            "milk chocolate chip", "mozzarella cheese", "muenster cheese", "orange american cheese",
            "parmesan cheese", "pizza cheese", "plain yogurt", "pot cheese", "reduced fat sour cream",
            "sour cream", "unsalted butter", "vanilla ice cream", "whipped cream", "whipping cream",
            "white chocolate", "white chocolate chip", "yellow american cheese", "yellow cheese");
}
