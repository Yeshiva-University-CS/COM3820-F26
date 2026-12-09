package edu.yu.parallel.cookbook;

import java.util.List;

/** The book's sections, used as recipe categories (given code). */
public final class Category {
    private Category() { }

    /** Every category, in book order. */
    public static final List<String> ALL = List.of("Dairy", "Fish", "Soup", "Salads", "Kugels & Sides", "Poultry",
            "Meat", "Cakes & Desserts", "Cookies & Bars", "Miscellaneous");

    /**
     * The recipe's category: its section.
     *
     * @throws IllegalArgumentException if the section is missing or not in {@link #ALL}
     */
    public static String of(Recipe recipe) {
        if (recipe.section() == null || !ALL.contains(recipe.section()))
            throw new IllegalArgumentException(recipe.id() + ": section " + recipe.section() + " is not a category");
        return recipe.section();
    }
}
