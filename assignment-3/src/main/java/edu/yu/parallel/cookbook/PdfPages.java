package edu.yu.parallel.cookbook;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.pdmodel.DefaultResourceCache;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

/**
 * Renders the pages of one PDF file (given code), with PDFBox.
 *
 * <p>Not thread-safe, and guarded: only the thread that opened it may use it.
 */
public final class PdfPages implements AutoCloseable {
    /** Default resolution: enough for the page service (which needs at least 72 dpi), and fast. */
    public static final float DPI = 100f;

    private final Path path;
    private final PDDocument doc;
    private final PDFRenderer renderer;
    private final Thread owner = Thread.currentThread();

    private PdfPages(Path path) throws IOException {
        this.path = path;
        doc = Loader.loadPDF(path.toFile());
        doc.setResourceCache(new DefaultResourceCache() {
            @Override
            public void put(COSObject indirect, PDXObject xobject) { }  // pages share no images; keep memory flat
        });
        renderer = new PDFRenderer(doc);
    }

    /** Opens a PDF for rendering by the calling thread. */
    public static PdfPages open(Path pdf) throws IOException {
        return new PdfPages(pdf);
    }

    /** The file name without ".pdf" ("cookbook1"); recipe ids use this name. */
    public String name() {
        String f = path.getFileName().toString();
        return f.toLowerCase().endsWith(".pdf") ? f.substring(0, f.length() - 4) : f;
    }

    /** Number of pages. */
    public int pageCount() {
        check();
        return doc.getNumberOfPages();
    }

    /** Page {@code page} (from 1) as a grayscale image at {@link #DPI}. */
    public BufferedImage render(int page) throws IOException {
        return render(page, DPI);
    }

    /** Page {@code page} (from 1) as a grayscale image at the given resolution. */
    public BufferedImage render(int page, float dpi) throws IOException {
        check();
        if (page < 1 || page > doc.getNumberOfPages())
            throw new IllegalArgumentException("page " + page + " of " + doc.getNumberOfPages());
        return renderer.renderImageWithDPI(page - 1, dpi, ImageType.GRAY);
    }

    @Override
    public void close() throws IOException {
        check();
        doc.close();
    }

    private void check() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException("a PdfPages may be used only by the thread that opened it; "
                    + "open one per thread");
    }
}
