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
import java.util.HexFormat;
import java.util.List;
import java.util.StringJoiner;

/**
 * The canonical text form of an index (given code), so indexes can be compared as files or hashes.
 *
 * <p>One line per recipe, in number order: {@code R <number> <id> <category> <kashrut>}, the
 * kashrut classes comma-separated in MEAT, DAIRY, PAREVE order; then one line per entry, in index
 * order: {@code <N|I|K> <word> <recipe> <value>}. Fields are separated by tabs; lines end with
 * "\n"; UTF-8.
 */
public final class Dump {
    private Dump() { }

    /**
     * Writes the dump to a file.
     *
     * @param recipes the numbered recipes ({@link Recipes#number})
     * @param index   all entries, sorted, without repeats
     * @throws IllegalArgumentException if the entries are not strictly ascending or name an unknown recipe
     */
    public static void write(Path file, List<Recipe> recipes, List<Entry> index) throws IOException {
        try (OutputStream out = Files.newOutputStream(file)) {
            write(out, recipes, index);
        }
    }

    /** SHA-256 of the dump, as 64 hex digits, without writing a file. */
    public static String sha256(List<Recipe> recipes, List<Entry> index) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (DigestOutputStream out = new DigestOutputStream(OutputStream.nullOutputStream(), md)) {
                write(out, recipes, index);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException | IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(OutputStream os, List<Recipe> recipes, List<Entry> index) throws IOException {
        Writer w = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8), 1 << 16);
        for (int i = 0; i < recipes.size(); i++) {
            Recipe r = recipes.get(i);
            StringJoiner k = new StringJoiner(",");
            for (Kashrut c : Kashrut.of(r)) k.add(c.label());
            w.write("R\t" + i + "\t" + r.id() + "\t" + Category.of(r) + "\t" + k + "\n");
        }
        Entry prev = null;
        for (Entry e : index) {
            if (prev != null && prev.compareTo(e) >= 0)
                throw new IllegalArgumentException("index not strictly ascending at " + prev + ", " + e);
            if (e.recipe() < 0 || e.recipe() >= recipes.size())
                throw new IllegalArgumentException("unknown recipe number in " + e);
            w.write(e.kind().code + "\t" + e.word() + "\t" + e.recipe() + "\t" + e.value() + "\n");
            prev = e;
        }
        w.flush();
    }
}
