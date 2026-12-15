package edu.yu.parallel;

import edu.yu.parallel.cookbook.Allergen;
import edu.yu.parallel.cookbook.Category;
import edu.yu.parallel.cookbook.Food;
import edu.yu.parallel.cookbook.FoodGroup;
import edu.yu.parallel.cookbook.Handoff;
import edu.yu.parallel.cookbook.Ingredient;
import edu.yu.parallel.cookbook.Kashrut;
import edu.yu.parallel.cookbook.Memory;
import edu.yu.parallel.cookbook.Recipe;
import edu.yu.parallel.cookbook.Recipes;
import edu.yu.parallel.cookbook.Report;
import edu.yu.parallel.cookbook.Similarity;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * HW4 part B: the sequential report (given code; do not change it). It is correct, it is the
 * baseline your speedup is measured against, and its report step is the reference for
 * {@link Report}'s definitions. Implement {@link Parallel}.
 *
 * <p>Steps: read the hand-off file that part A wrote, assemble whole recipes and number them,
 * resolve every name through the redirects, compute the report, find near-duplicates. Last it
 * prints the process's peak memory ({@link Memory}).
 *
 * <p>Run (from the {@code recipe-report} folder, after {@code mvn package}):
 * {@code java -cp target/recipe-report-1.0.jar edu.yu.parallel.Sequential --in HANDOFF [--report FILE]}.
 */
public class Sequential {

    public static void main(String[] args) throws Exception {
        long t0 = System.nanoTime();
        Path in = null, reportFile = null;
        for (int a = 0; a < args.length; a++) {
            switch (args[a]) {
                case "--in" -> in = Path.of(args[++a]);
                case "--report" -> reportFile = Path.of(args[++a]);
                default -> throw new IllegalArgumentException("unknown argument " + args[a]);
            }
        }
        if (in == null) throw new IllegalArgumentException("--in HANDOFF is required");

        // 1. Read the hand-off file.
        Handoff handoff = Handoff.read(in);
        List<Recipe> fromPages = handoff.recipeObjects();
        long t1 = lap("read", t0, handoff.pages().size() + " pages, " + fromPages.size() + " recipe objects, "
                + handoff.foods().size() + " names answered");

        // 2. Assemble: whole recipes as they are; parts of multi-page recipes grouped by id and joined.
        List<Recipe> whole = new ArrayList<>();
        Map<String, List<Recipe>> parts = new LinkedHashMap<>();
        for (Recipe r : fromPages) {
            if (r.isWhole()) whole.add(r);
            else parts.computeIfAbsent(r.id(), k -> new ArrayList<>()).add(r);
        }
        for (List<Recipe> chain : parts.values()) whole.add(Recipes.join(chain));
        List<Recipe> recipes = Recipes.number(whole);  // recipe number = position in this list
        long t2 = lap("assemble", t1, recipes.size() + " recipes (" + parts.size() + " joined from parts)");

        // 3. Report: names resolved through the redirects, then the report items.
        Map<String, Food> foods = resolve(handoff.foods());
        Report report = report(recipes, foods);
        String reportHash = Report.sha256(report);
        if (reportFile != null) Report.write(reportFile, report);
        long t3 = lap("report", t2, report.resolved() + " of " + report.names() + " names resolved; sha256 "
                + reportHash.substring(0, 16) + "...");

        // 4. Near-duplicates: all pairs i < j of canonical texts.
        List<String> texts = new ArrayList<>();
        for (Recipe r : recipes) texts.add(Similarity.canonicalText(r));
        List<int[]> dups = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++)
            for (int j = i + 1; j < texts.size(); j++)
                if (Similarity.isDuplicate(texts.get(i), texts.get(j))) dups.add(new int[] {i, j});
        lap("duplicates", t3, dups.size() + " pairs");
        for (int[] d : dups) System.out.printf("    %s ~ %s%n", recipes.get(d[0]).id(), recipes.get(d[1]).id());

        System.out.printf("total %s%n", ms(System.nanoTime() - t0));
        System.out.println(Memory.peakLine());
    }

    /** The recipe's names: the distinct canonical names of its lines, in order of first appearance. */
    static Set<String> names(Recipe r) {
        Set<String> out = new LinkedHashSet<>();
        for (Ingredient ing : r.ingredients()) out.addAll(ing.names());
        return out;
    }

    /** Name -> final food, for every name whose redirects all have answers. */
    static Map<String, Food> resolve(Map<String, Food> answers) {
        Map<String, Food> out = new HashMap<>();
        for (String n : answers.keySet()) {
            Food f = answers.get(n);
            while (f != null && f.isRedirect()) f = answers.get(f.redirect());
            if (f != null) out.put(n, f);
        }
        return out;
    }

    /** The report (see {@link Report} for each item's definition). */
    static Report report(List<Recipe> recipes, Map<String, Food> foods) {
        long names = 0, resolved = 0;
        Map<String, Map<Kashrut, Long>> kashrut = new HashMap<>();
        Map<String, Long> foodCounts = new HashMap<>();
        Map<Allergen, Map<String, Long>> allergenFree = new HashMap<>();
        Map<String, Map<FoodGroup, Long>> groups = new HashMap<>();
        Map<List<String>, Long> pairCounts = new HashMap<>();
        Map<String, Recipe> most = new HashMap<>(), fewest = new HashMap<>();
        Map<String, Integer> mostSize = new HashMap<>(), fewestSize = new HashMap<>();
        List<String> pareveNutFree = new ArrayList<>();

        for (Recipe r : recipes) {  // in id order
            String category = Category.of(r);
            Set<String> ns = names(r);
            TreeSet<String> recipeFoods = new TreeSet<>();
            Map<String, Food> byName = new HashMap<>();
            boolean complete = true;
            for (String n : ns) {
                names++;
                Food f = foods.get(n);
                if (f == null) {
                    complete = false;
                } else {
                    resolved++;
                    recipeFoods.add(f.name());
                    byName.put(f.name(), f);
                }
            }
            Set<Kashrut> classes = Kashrut.of(r, foods);
            for (Kashrut k : classes) kashrut.computeIfAbsent(category, c -> new HashMap<>()).merge(k, 1L, Long::sum);
            for (String food : recipeFoods) foodCounts.merge(food, 1L, Long::sum);
            if (complete) {
                for (Allergen a : Allergen.values()) {
                    boolean free = true;
                    for (Food f : byName.values()) if (f.allergens().contains(a)) free = false;
                    if (free) allergenFree.computeIfAbsent(a, x -> new HashMap<>()).merge(category, 1L, Long::sum);
                }
            }
            for (Food f : byName.values())
                groups.computeIfAbsent(category, c -> new HashMap<>()).merge(f.group(), 1L, Long::sum);
            List<String> sorted = new ArrayList<>(recipeFoods);
            for (int i = 0; i < sorted.size(); i++)
                for (int j = i + 1; j < sorted.size(); j++)
                    pairCounts.merge(List.of(sorted.get(i), sorted.get(j)), 1L, Long::sum);
            int size = recipeFoods.size();
            if (!most.containsKey(category) || size > mostSize.get(category)) {
                most.put(category, r);
                mostSize.put(category, size);
            }
            if (!fewest.containsKey(category) || size < fewestSize.get(category)) {
                fewest.put(category, r);
                fewestSize.put(category, size);
            }
            if (complete && classes.contains(Kashrut.PAREVE)) {
                boolean nutFree = true;
                for (Food f : byName.values())
                    if (f.allergens().contains(Allergen.TREE_NUTS) || f.allergens().contains(Allergen.PEANUTS)) nutFree = false;
                if (nutFree) pareveNutFree.add(r.id());
            }
        }

        List<Report.FoodCount> topFoods = new ArrayList<>();
        for (Map.Entry<String, Long> e : foodCounts.entrySet()) topFoods.add(new Report.FoodCount(e.getKey(), e.getValue()));
        topFoods.sort(Report.FOOD_ORDER);
        List<Report.PairCount> topPairs = new ArrayList<>();
        for (Map.Entry<List<String>, Long> e : pairCounts.entrySet())
            topPairs.add(new Report.PairCount(e.getKey().get(0), e.getKey().get(1), e.getValue()));
        topPairs.sort(Report.PAIR_ORDER);
        Map<String, Report.Extremes> extremes = new HashMap<>();
        for (String c : most.keySet()) extremes.put(c, new Report.Extremes(most.get(c).id(), fewest.get(c).id()));
        Collections.sort(pareveNutFree);
        return new Report(names, resolved, kashrut, topFoods.subList(0, Math.min(Report.TOP, topFoods.size())),
                allergenFree, groups, topPairs.subList(0, Math.min(Report.TOP, topPairs.size())), extremes, pareveNutFree);
    }

    static long lap(String phase, long since, String what) {
        long now = System.nanoTime();
        System.out.printf("%-11s %9s  %s%n", phase, ms(now - since), what);
        return now;
    }

    static String ms(long nanos) {
        return String.format("%.1f ms", nanos / 1e6);
    }
}
