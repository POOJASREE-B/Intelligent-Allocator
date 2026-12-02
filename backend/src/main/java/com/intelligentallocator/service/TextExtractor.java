package com.intelligentallocator.service;

import com.intelligentallocator.domain.ExtractionStatus;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

/**
 * Pulls plain text out of uploaded files so skills can be recognised in them. Supported: PDF (text layer; pages without one, i.e. scans, go
 * through OCR), DOCX, images (OCR) and plain-text-like files. Anything else is still stored as proof of knowledge but no text is read from it.
 * A damaged file never breaks an upload, it yields status FAILED - and that includes a failure of the Java runtime itself (a missing native
 * library is an Error, not an Exception, and used to escape as an HTTP 500).
 */
@Component
public class TextExtractor {
    static final int MAX_TEXT_CHARS = 250_000;
    static final int MAX_PDF_PAGES = 120;
    static final int MAX_ZIP_ENTRIES = 3000;
    static final long MAX_ZIP_UNPACKED = 60L * 1024 * 1024;
    private static final Set<String> TEXT_EXTENSIONS = Set.of(".txt", ".md", ".markdown", ".csv", ".tsv", ".json", ".log", ".rst", ".xml", ".yaml", ".yml", ".html", ".htm", ".tex");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(TextExtractor.class);
    private final OcrService ocr;

    public TextExtractor(OcrService ocr) { this.ocr = ocr; }

    public record Extraction(ExtractionStatus status, String text, String detail) {}

    public Extraction extract(String filename, byte[] data) {
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.')) : "";
        try {
            if (startsWith(data, "%PDF-") || ext.equals(".pdf")) return pdf(data);
            if (ext.equals(".docx") || (startsWith(data, "PK") && ext.isEmpty() && looksLikeDocx(data))) return docx(data);
            if (OcrService.looksLikeImage(ext, data)) return image(data);
            if (TEXT_EXTENSIONS.contains(ext) || (ext.isEmpty() && probablyText(data))) {
                String text = decode(data);
                if (ext.equals(".html") || ext.equals(".htm") || ext.equals(".xml")) text = TAG.matcher(text).replaceAll(" ");
                return result(text, "");
            }
            return new Extraction(ExtractionStatus.UNSUPPORTED, null, "Stored as proof; text cannot be read from this file type.");
        } catch (Exception | LinkageError | StackOverflowError | OutOfMemoryError e) {
            log.warn("could not read an uploaded file", e);
            return new Extraction(ExtractionStatus.FAILED, null, "Could not read the file. It may be damaged or in a format that cannot be read.");
        }
    }

    static String clean(String text) {
        String t = text.replace('\u0000', ' ').replaceAll("[ \\t\\r\\f\\u000B]+", " ").replaceAll("\\n\\s*\\n+", "\n\n").strip();
        return t.length() > MAX_TEXT_CHARS ? t.substring(0, MAX_TEXT_CHARS) : t;
    }

    private static Extraction result(String text, String note) {
        String cleaned = clean(text);
        if (cleaned.length() < 20) return new Extraction(ExtractionStatus.EMPTY, null, "No readable text was found." + (note.isEmpty() ? "" : " (" + note + ")"));
        return new Extraction(ExtractionStatus.OK, cleaned, String.format(Locale.ROOT, "Read %,d characters%s.", cleaned.length(), note));
    }

    private static boolean startsWith(byte[] data, String prefix) {
        byte[] p = prefix.getBytes(StandardCharsets.US_ASCII);
        if (data.length < p.length) return false;
        for (int i = 0; i < p.length; i++) if (data[i] != p[i]) return false;
        return true;
    }

    private static String decode(byte[] data) {
        if (data.length >= 2 && ((data[0] == (byte) 0xFF && data[1] == (byte) 0xFE) || (data[0] == (byte) 0xFE && data[1] == (byte) 0xFF))) return new String(data, StandardCharsets.UTF_16);
        for (Charset cs : List.of(StandardCharsets.UTF_8, Charset.forName("windows-1252"))) {
            try {
                String s = cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
                return s.startsWith("﻿") ? s.substring(1) : s;
            } catch (CharacterCodingException ignored) { /* try the next one */ }
        }
        return new String(data, StandardCharsets.ISO_8859_1);
    }

    private static boolean probablyText(byte[] data) {
        int n = Math.min(4096, data.length);
        if (n == 0) return false;
        int printable = 0;
        for (int i = 0; i < n; i++) {
            int b = data[i] & 0xFF;
            if (b == 0) return false;
            if (b == 9 || b == 10 || b == 13 || (b >= 32 && b < 127) || b >= 128) printable++;
        }
        return (double) printable / n > 0.95;
    }

    private Extraction image(byte[] data) {
        try {
            return result(ocr.imageText(data), " using OCR");
        } catch (OcrService.Unavailable e) {
            return new Extraction(ExtractionStatus.UNSUPPORTED, null, "Stored as proof; the OCR engine is not available (" + e.getMessage() + ").");
        } catch (IOException e) {
            return new Extraction(ExtractionStatus.FAILED, null, "Could not read text from the image (" + e.getMessage() + ").");
        }
    }

    private Extraction pdf(byte[] data) throws IOException {
        try (PDDocument doc = Loader.loadPDF(data)) {
            if (doc.isEncrypted()) return new Extraction(ExtractionStatus.FAILED, null, "The PDF is password protected.");
            PDFTextStripper stripper = new PDFTextStripper();
            int pages = Math.min(doc.getNumberOfPages(), MAX_PDF_PAGES);
            List<String> parts = new ArrayList<>();
            int total = 0;
            List<Integer> scanned = new ArrayList<>();
            for (int page = 1; page <= pages && total <= MAX_TEXT_CHARS; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(doc);
                if (text.strip().length() < 25) scanned.add(page - 1);
                parts.add(text);
                total += text.length();
            }
            // Pages with (almost) no text layer are scans: read them with OCR and keep the page order.
            String note = "";
            if (!scanned.isEmpty()) {
                try {
                    var recognised = ocr.pdfPages(doc, scanned);
                    recognised.forEach(parts::set);
                    if (recognised.values().stream().anyMatch(t -> !t.isBlank())) note = " (" + recognised.size() + " scanned page" + (recognised.size() == 1 ? "" : "s") + " read using OCR)";
                } catch (OcrService.Unavailable e) {
                    note = " (scanned pages could not be read: OCR engine not available)";
                } catch (IOException | LinkageError e) {
                    log.warn("OCR of scanned PDF pages failed", e);
                    note = " (scanned pages could not be read: " + e.getClass().getSimpleName() + ")";
                }
            }
            return result(String.join("\n", parts), note);
        }
    }

    private static boolean looksLikeDocx(byte[] data) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) if (e.getName().equals("word/document.xml")) return true;
        } catch (IOException ignored) { /* not a zip */ }
        return false;
    }

    /** A .docx is a zip file; a few kilobytes can expand to gigabytes (zip bomb), so the unpacked size is counted before POI reads anything. */
    private static void checkZip(byte[] data) throws IOException {
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[16 * 1024];
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (++entries > MAX_ZIP_ENTRIES) throw new IOException("document has too many parts");
                for (int n; (n = zip.read(buffer)) > 0; ) {
                    total += n;
                    if (total > MAX_ZIP_UNPACKED) throw new IOException("document is unreasonably large when unpacked");
                }
            }
        }
    }

    private Extraction docx(byte[] data) throws IOException {
        checkZip(data);
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(data))) {
            List<String> parts = new ArrayList<>();
            for (XWPFParagraph p : doc.getParagraphs()) parts.add(p.getText());
            for (XWPFTable table : doc.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (XWPFTableCell cell : row.getTableCells()) cells.add(cell.getText());
                    parts.add(String.join(" | ", cells));
                }
            }
            return result(String.join("\n", parts), "");
        }
    }
}
