package edu.yu.parallel.cookbook;

import java.util.List;

/**
 * A recipe as the page service returns it, or a whole recipe made by {@link Recipes#join} (given code).
 * Lists are unmodifiable.
 *
 * @param id           "&lt;pdf&gt;/page-NNN#k"; every part of a multi-page recipe carries part 1's id
 * @param pdf          "cookbook1" or "cookbook2"
 * @param page         page number in the PDF, from 1
 * @param section      the book's section (see {@link Category}), or null
 * @param title        the title
 * @param source       who contributed it, or null
 * @param servings     as printed, or null
 * @param times        as printed, or null
 * @param ingredients  ingredient lines in printed order
 * @param steps        method steps in printed order
 * @param notes        notes
 * @param tags         descriptive tags (not a fixed vocabulary)
 * @param continuation null for a recipe that is whole on its page
 */
public record Recipe(String id, String pdf, int page, String section, String title, String source,
                     String servings, String times, List<Ingredient> ingredients, List<String> steps,
                     List<String> notes, List<String> tags, Continuation continuation) {
    public Recipe {
        ingredients = List.copyOf(ingredients);
        steps = List.copyOf(steps);
        notes = List.copyOf(notes);
        tags = List.copyOf(tags);
    }

    /** True if this is a whole recipe (not one part of a multi-page recipe). */
    public boolean isWhole() {
        return continuation == null;
    }
}
