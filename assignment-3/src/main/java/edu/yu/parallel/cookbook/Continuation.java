package edu.yu.parallel.cookbook;

/**
 * Marks one part of a recipe printed across several pages (given code).
 *
 * @param id   the recipe id, the same in every part (part 1's page and position)
 * @param part 1..n
 * @param last true on part n
 */
public record Continuation(String id, int part, boolean last) { }
