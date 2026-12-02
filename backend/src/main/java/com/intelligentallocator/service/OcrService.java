package com.intelligentallocator.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Reads text out of images and scanned PDF pages with the Tesseract engine (the Docker image installs it; on a machine without it the
 * service reports "not available" and the upload still succeeds, the file is simply stored as proof).
 *
 * <p>Tesseract is called as a separate process, not through a native binding: a crash or hang in the engine can then never take the API
 * down, each call has a hard timeout, and no extra Java dependency is needed. The earlier Python edition used RapidOCR; Tesseract was
 * chosen because it is the established open-source engine with a one-line install on every platform and a documented accuracy profile.
 * Like any OCR it makes recognition mistakes, so skills found this way are only suggestions the employee can correct.
 *
 * <p>Limits (same intent as the earlier edition): at most {@value #MAX_OCR_PAGES} pages, a wall-clock budget per file, images over
 * {@value #MAX_PIXELS} pixels are refused before decoding, larger images are scaled down.
 */
@Component
public class OcrService {
    private static final Logger log = LoggerFactory.getLogger(OcrService.class);
    static final int MAX_OCR_PAGES = 8;
    static final long TIME_BUDGET_SECONDS = 90;
    static final long MAX_PIXELS = 40_000_000L;
    static final int MAX_SIDE = 2600;
    static final float PDF_RENDER_SCALE = 2.0f;
    private static final byte[][] MAGIC = {
        {(byte) 0x89, 'P', 'N', 'G'}, {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}, {'B', 'M'}, {'I', 'I', '*', 0}, {'M', 'M', 0, '*'}, {'G', 'I', 'F', '8'}};

    private final String command;
    private final Semaphore slots = new Semaphore(2);      // OCR is CPU heavy: two files at a time, others wait their turn
    private volatile Boolean available;
    private volatile String unavailableReason = "";

    public OcrService(@Value("${app.ocr.command:tesseract}") String command) { this.command = command; }

    /** Thrown when the OCR engine cannot be used at all (not installed). */
    public static class Unavailable extends RuntimeException {
        public Unavailable(String message) { super(message); }
    }

    public static boolean looksLikeImage(String ext, byte[] data) {
        if (java.util.Set.of(".png", ".jpg", ".jpeg", ".bmp", ".tif", ".tiff", ".webp", ".gif").contains(ext)) return true;
        for (byte[] magic : MAGIC) if (startsWith(data, magic)) return true;
        return data.length > 12 && startsWith(data, new byte[] {'R', 'I', 'F', 'F'}) && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P';
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }

    public boolean isAvailable() {
        Boolean known = available;
        if (known != null) return known;
        synchronized (this) {
            if (available == null) {
                try {
                    Process p = new ProcessBuilder(command, "--version").redirectErrorStream(true).start();
                    p.getInputStream().readAllBytes();
                    boolean ok = p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0;
                    unavailableReason = ok ? "" : "the OCR engine did not start";
                    available = ok;
                } catch (IOException | InterruptedException e) {
                    if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                    unavailableReason = "Tesseract is not installed";
                    available = false;
                }
                log.info("OCR engine: {}", available ? "Tesseract is available" : unavailableReason);
            }
            return available;
        }
    }

    public String unavailableReason() { return unavailableReason; }

    /** Text of one image file (multi-page TIFF: every page, within the time budget). */
    public String imageText(byte[] data) throws IOException {
        requireEngine();
        checkPixels(data);
        byte[] png = scaleDownIfNeeded(data);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIME_BUDGET_SECONDS);
        return acquireAndRun(() -> runTesseract(png != null ? png : data, png != null ? ".png" : suffixFor(data), deadline));
    }

    /** OCR of the given 0-based pages of an already opened PDF (the pages that have no text layer). */
    public Map<Integer, String> pdfPages(PDDocument doc, List<Integer> pageNumbers) throws IOException {
        requireEngine();
        Map<Integer, String> out = new LinkedHashMap<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIME_BUDGET_SECONDS);
        PDFRenderer renderer = new PDFRenderer(doc);
        for (int number : pageNumbers.subList(0, Math.min(MAX_OCR_PAGES, pageNumbers.size()))) {
            if (System.nanoTime() > deadline) break;
            PDPage page = doc.getPage(number);
            float width = Math.max(1f, page.getCropBox().getWidth()), height = Math.max(1f, page.getCropBox().getHeight());
            // A page can declare any size: render it so the longest side is at most MAX_SIDE pixels, never gigabytes of bitmap.
            float scale = Math.min(PDF_RENDER_SCALE, MAX_SIDE / Math.max(width, height));
            BufferedImage image = renderer.renderImage(number, scale, ImageType.GRAY);
            java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            image.flush();
            out.put(number, acquireAndRun(() -> runTesseract(png.toByteArray(), ".png", deadline)));
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------------- internals
    private void requireEngine() {
        if (!isAvailable()) throw new Unavailable(unavailableReason);
    }

    private interface Job { String run() throws IOException; }

    private String acquireAndRun(Job job) throws IOException {
        try {
            slots.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted while waiting for the OCR engine");
        }
        try {
            return job.run();
        } finally {
            slots.release();
        }
    }

    private static void checkPixels(byte[] data) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) return;                    // a format Java cannot size (for example WebP): the time budget and the 15 MB file limit still apply
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) throw new IOException("the image is too large to read (more than 40 megapixels)");
            } finally {
                reader.dispose();
            }
        }
    }

    /** Images with a very long side are shrunk (text in a CV stays legible and recognition is much faster); null means "send as is". */
    private static byte[] scaleDownIfNeeded(byte[] data) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(data));
            if (image == null || Math.max(image.getWidth(), image.getHeight()) <= MAX_SIDE) return null;
            double factor = (double) MAX_SIDE / Math.max(image.getWidth(), image.getHeight());
            int w = Math.max(1, (int) (image.getWidth() * factor)), h = Math.max(1, (int) (image.getHeight() * factor));
            BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
            var g = small.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(image, 0, 0, w, h, null);
            g.dispose();
            java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
            ImageIO.write(small, "png", png);
            return png.toByteArray();
        } catch (IOException | RuntimeException e) {
            return null;                                       // let Tesseract try the original
        }
    }

    private static String suffixFor(byte[] data) {
        if (startsWith(data, MAGIC[0])) return ".png";
        if (startsWith(data, MAGIC[1])) return ".jpg";
        if (startsWith(data, MAGIC[2])) return ".bmp";
        if (startsWith(data, MAGIC[3]) || startsWith(data, MAGIC[4])) return ".tif";
        if (startsWith(data, MAGIC[5])) return ".gif";
        return ".webp";
    }

    private String runTesseract(byte[] image, String suffix, long deadlineNanos) throws IOException {
        Path dir = Files.createTempDirectory("ocr-");
        try {
            Path input = dir.resolve("in" + suffix);
            Files.write(input, image);
            Path base = dir.resolve("out");
            ProcessBuilder pb = new ProcessBuilder(command, input.toString(), base.toString(), "-l", "eng", "--psm", "3")
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
            pb.environment().put("OMP_THREAD_LIMIT", "1");     // one thread per run, otherwise parallel runs fight over the CPU
            Process process = pb.start();
            long remaining = Math.max(5_000_000_000L, deadlineNanos - System.nanoTime());
            try {
                if (!process.waitFor(remaining, TimeUnit.NANOSECONDS)) {
                    process.destroyForcibly();
                    throw new IOException("the OCR engine took too long");
                }
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("interrupted while reading the image");
            }
            Path text = dir.resolve("out.txt");
            if (process.exitValue() != 0 || !Files.exists(text)) throw new IOException("the OCR engine could not read this image");
            return new String(Files.readAllBytes(text), StandardCharsets.UTF_8);
        } finally {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (IOException ignored) { /* temp dir left behind is harmless */ }
        }
    }
}
