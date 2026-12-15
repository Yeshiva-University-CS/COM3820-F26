package edu.yu.parallel.cookbook;

import java.util.List;

/**
 * One ingredient line (given code).
 *
 * @param text     the line as printed
 * @param quantity the amount, or null
 * @param unit     the unit, or null
 * @param item     the food part of the line, or null
 * @param note     the note after the item ("chopped"), or null
 * @param group    sub-recipe heading ("Dressing"), null for the main list
 */
public record Ingredient(String text, String quantity, String unit, String item, String note, String group) {
    /** Canonical names of the foods this line names (see {@link Normalize#ingredientNames}). */
    public List<String> names() {
        return Normalize.ingredientNames(this);
    }
}
