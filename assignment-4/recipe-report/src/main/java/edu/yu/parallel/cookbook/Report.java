package edu.yu.parallel.cookbook;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * The analytics report over the whole recipes (given code: the record types, the canonical text
 * form and its hash; you compute the contents).
 *
 * <h2>Terms</h2>
 * <ul>
 *   <li>The recipes are the whole, numbered recipes ({@link Recipes#number}).</li>
 *   <li>A recipe's names are the distinct canonical names of all its ingredient lines
 *       ({@link Ingredient#names}).</li>
 *   <li>A name is resolved when the food service has answered it (in the hand-off file) with a food, following
 *       redirects ({@link Food#redirect}) until a food. Different names may resolve to the same
 *       food; the food's name is {@link Food#name} of that final answer.</li>
 *   <li>A recipe's foods are the distinct foods its resolved names resolve to. A recipe is
 *       complete when all its names are resolved.</li>
 *   <li>A recipe's kashrut is {@link Kashrut#of(Recipe, Map)}; its category is
 *       {@link Category#of}.</li>
 * </ul>
 *
 * <h2>Contents</h2>
 *
 * @param names              the number of (recipe, name) pairs: the sum over recipes of their
 *                           number of names
 * @param resolved           how many of those pairs have a resolved name
 * @param kashrutByCategory  for each category and kashrut class, the number of recipes of the
 *                           category whose kashrut contains the class (a recipe with two classes
 *                           counts under both)
 * @param topFoods           the 25 foods in the most recipes, with the number of recipes whose
 *                           foods include them; most recipes first, ties by food name (String
 *                           order); all foods if fewer than 25
 * @param allergenFree       for each allergen and category, the number of complete recipes of
 *                           the category none of whose foods has the allergen
 * @param groupsByCategory   for each category and food group, the number of (recipe, food)
 *                           pairs, over the category's recipes and each recipe's foods, whose
 *                           food is in the group
 * @param topPairs           the 25 pairs of different foods that are together among the foods of
 *                           the most recipes, with that number of recipes; each pair with its
 *                           names in String order (first before second); most recipes first, ties
 *                           by first name, then second name; all pairs if fewer than 25
 * @param extremes           for each category that has at least one recipe: the id of its recipe
 *                           with the most foods and the id of its recipe with the fewest foods,
 *                           ties by the smaller id (String order)
 * @param pareveNutFree      the ids, in String order, of the complete recipes whose kashrut
 *                           contains PAREVE and none of whose foods has TREE_NUTS or PEANUTS
 *
 * <p>In the maps, a missing key counts as 0; maps and lists may be of any implementation. The
 * canonical text form ({@link #write}) does not depend on map order.
 */
public record Report(long names, long resolved, Map<String, Map<Kashrut, Long>> kashrutByCategory,
                     List<FoodCount> topFoods, Map<Allergen, Map<String, Long>> allergenFree,
                     Map<String, Map<FoodGroup, Long>> groupsByCategory, List<PairCount> topPairs,
                     Map<String, Extremes> extremes, List<String> pareveNutFree) {

    /** How many entries {@link #topFoods} and {@link #topPairs} hold. */
    public static final int TOP = 25;

    /** A food and the number of recipes whose foods include it. */
    public record FoodCount(String food, long recipes) { }

    /** Two different foods (first before second in String order) and the number of recipes with both. */
    public record PairCount(String first, String second, long recipes) { }

    /** A category's recipes with the most and with the fewest foods, by id. */
    public record Extremes(String most, String fewest) { }

    /** Order of {@link #topFoods}: most recipes first, then by food name. */
    public static final Comparator<FoodCount> FOOD_ORDER =
            Comparator.comparingLong(FoodCount::recipes).reversed().thenComparing(FoodCount::food);

    /** Order of {@link #topPairs}: most recipes first, then by first name, then by second name. */
    public static final Comparator<PairCount> PAIR_ORDER = Comparator.comparingLong(PairCount::recipes).reversed()
            .thenComparing(PairCount::first).thenComparing(PairCount::second);

    /**
     * Writes the canonical text form to a file. Lines, fields separated by tabs, UTF-8, each line
     * ending with "\n":
     * <ul>
     *   <li>{@code names <names> <resolved>}</li>
     *   <li>{@code K <category> <class> <count>} for every category ({@link Category#ALL} order)
     *       and kashrut class (enum order)</li>
     *   <li>{@code T <rank> <food> <recipes>} for each top food, rank from 1</li>
     *   <li>{@code A <allergen> <category> <count>} for every allergen and category</li>
     *   <li>{@code G <category> <group> <count>} for every category and food group</li>
     *   <li>{@code P <rank> <first> <second> <recipes>} for each top pair</li>
     *   <li>{@code E <category> <most> <fewest>} for each category in {@link #extremes}, in
     *       {@link Category#ALL} order</li>
     *   <li>{@code S <id>} for each pareve nut-free recipe</li>
     * </ul>
     *
     * @throws IllegalArgumentException if the report breaks a rule the text form can check: a top
     *                                  list longer than {@link #TOP} or out of order, a pair not in
     *                                  order, a key that is not a category, ids out of order
     */
    public static void write(Path file, Report report) throws IOException {
        try (OutputStream out = Files.newOutputStream(file)) {
            write(out, report);
        }
    }

    /** SHA-256 of the canonical text form, as 64 hex digits, without writing a file. */
    public static String sha256(Report report) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (DigestOutputStream out = new DigestOutputStream(OutputStream.nullOutputStream(), md)) {
                write(out, report);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(OutputStream os, Report r) throws IOException {
        check(r);
        Writer w = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8), 1 << 16);
        w.write("names\t" + r.names() + "\t" + r.resolved() + "\n");
        for (String c : Category.ALL)
            for (Kashrut k : Kashrut.values())
                w.write("K\t" + c + "\t" + k.label() + "\t" + count(inner(r.kashrutByCategory(), c), k) + "\n");
        for (int i = 0; i < r.topFoods().size(); i++) {
            FoodCount f = r.topFoods().get(i);
            w.write("T\t" + (i + 1) + "\t" + f.food() + "\t" + f.recipes() + "\n");
        }
        for (Allergen a : Allergen.values())
            for (String c : Category.ALL)
                w.write("A\t" + a + "\t" + c + "\t" + count(inner(r.allergenFree(), a), c) + "\n");
        for (String c : Category.ALL)
            for (FoodGroup g : FoodGroup.values())
                w.write("G\t" + c + "\t" + g + "\t" + count(inner(r.groupsByCategory(), c), g) + "\n");
        for (int i = 0; i < r.topPairs().size(); i++) {
            PairCount p = r.topPairs().get(i);
            w.write("P\t" + (i + 1) + "\t" + p.first() + "\t" + p.second() + "\t" + p.recipes() + "\n");
        }
        for (String c : Category.ALL) {
            Extremes e = r.extremes().get(c);
            if (e != null) w.write("E\t" + c + "\t" + e.most() + "\t" + e.fewest() + "\n");
        }
        for (String id : r.pareveNutFree()) w.write("S\t" + id + "\n");
        w.flush();
    }

    private static void check(Report r) {
        for (Map<String, ?> m : List.of(r.kashrutByCategory(), r.groupsByCategory(), r.extremes()))
            for (String c : m.keySet())
                if (!Category.ALL.contains(c)) throw new IllegalArgumentException("not a category: " + c);
        for (Map<String, Long> m : r.allergenFree().values())
            for (String c : m.keySet())
                if (!Category.ALL.contains(c)) throw new IllegalArgumentException("not a category: " + c);
        if (r.topFoods().size() > TOP || r.topPairs().size() > TOP)
            throw new IllegalArgumentException("a top list is longer than " + TOP);
        for (int i = 1; i < r.topFoods().size(); i++)
            if (FOOD_ORDER.compare(r.topFoods().get(i - 1), r.topFoods().get(i)) >= 0)
                throw new IllegalArgumentException("topFoods out of order at " + r.topFoods().get(i));
        for (PairCount p : r.topPairs())
            if (p.first().compareTo(p.second()) >= 0) throw new IllegalArgumentException("pair not in order: " + p);
        for (int i = 1; i < r.topPairs().size(); i++)
            if (PAIR_ORDER.compare(r.topPairs().get(i - 1), r.topPairs().get(i)) >= 0)
                throw new IllegalArgumentException("topPairs out of order at " + r.topPairs().get(i));
        for (int i = 1; i < r.pareveNutFree().size(); i++)
            if (r.pareveNutFree().get(i - 1).compareTo(r.pareveNutFree().get(i)) >= 0)
                throw new IllegalArgumentException("pareveNutFree out of order at " + r.pareveNutFree().get(i));
    }

    private static <K, V> V inner(Map<K, V> m, K k) {
        return m == null ? null : m.get(k);
    }

    private static long count(Map<?, Long> m, Object k) {
        Long v = m == null ? null : m.get(k);
        return v == null ? 0 : v;
    }
}
