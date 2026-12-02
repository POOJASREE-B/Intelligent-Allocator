package com.intelligentallocator.catalog;

import com.intelligentallocator.util.TextNorm;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Which single words are ordinary writing rather than a skill, measured instead of listed by hand.
 *
 * <p>The TalentCLEF corpus is a set of real CVs. A word that appears in a large share of them ("communication", "management", "forth",
 * "office") says nothing about one person, even when a catalogue contains a skill with that name. The set is every word stem whose document
 * frequency reaches {@code minShare} of the corpus. If the corpus is not available the set is empty and a log line says so: extraction then
 * falls back to the other rules (exact spelling, no generic descriptors), it never fails.
 */
public final class OrdinaryWords {
    public static final double DEFAULT_MIN_SHARE = 0.10;
    private static final int MIN_DOCUMENTS = 50;

    private OrdinaryWords() {}

    /** Result of a measurement: the stems and how many documents they were measured on. */
    public record Measured(Set<String> stems, int documents) {}

    public static Measured fromDirectory(Path rawDir, double minShare) throws IOException {
        if (rawDir == null || !Files.isDirectory(rawDir)) return new Measured(Set.of(), 0);
        Path zip = null;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(rawDir, "*alent*.zip")) {
            for (Path p : stream) { zip = p; break; }
        }
        if (zip == null) return new Measured(Set.of(), 0);
        return fromZip(zip, minShare);
    }

    public static Measured fromZip(Path zip, double minShare) throws IOException {
        Map<String, Integer> documentFrequency = new HashMap<>();
        int documents = 0;
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> entries = zf.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.contains("/en/corpus/") || name.contains("/test/")) continue;
                String text;
                try (InputStream in = zf.getInputStream(entry)) { text = new String(in.readNBytes(1_000_000), StandardCharsets.UTF_8); }
                Set<String> seen = new HashSet<>();
                for (String token : TextNorm.tokens(text)) if (token.length() >= 3 && !TextNorm.STOPWORDS.contains(token)) seen.add(TextNorm.stem(token));
                for (String stem : seen) documentFrequency.merge(stem, 1, Integer::sum);
                documents++;
            }
        }
        if (documents < MIN_DOCUMENTS) return new Measured(Set.of(), documents);
        Set<String> ordinary = new HashSet<>();
        for (Map.Entry<String, Integer> e : documentFrequency.entrySet()) if (e.getValue() >= minShare * documents) ordinary.add(e.getKey());
        return new Measured(ordinary, documents);
    }
}
