package edu.yu.parallel.cookbook;

import java.util.Set;

/**
 * What the food service knows about one canonical ingredient name (given code): either a food, or
 * a redirect to another name.
 *
 * <p>A redirect means the name is another way of naming a food (a misspelling, a brand, a part
 * such as "broccoli floret"); look up {@link #redirect} to get the food. A redirect's target may
 * itself redirect. For a redirect, kashrut and group are null and allergens empty.
 *
 * @param name      the name looked up
 * @param kashrut   MEAT, DAIRY or PAREVE; null for a redirect
 * @param group     the food group; null for a redirect
 * @param allergens the allergens the food contains (unmodifiable)
 * @param redirect  the name to look up instead, or null for a food
 */
public record Food(String name, Kashrut kashrut, FoodGroup group, Set<Allergen> allergens, String redirect) {
    public Food {
        allergens = Set.copyOf(allergens);
    }

    /** True if this is a redirect, not a food. */
    public boolean isRedirect() {
        return redirect != null;
    }
}
