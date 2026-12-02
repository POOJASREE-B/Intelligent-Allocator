package com.intelligentallocator.catalog;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Which skill names are also everyday English words ("Go", "Swift", "Spark", "Design", "Security", "Excel")?
 *
 * <p>Matching such a name anywhere in a CV is how "worked with a team to Go to market" becomes the programming language Go. The word list
 * ({@code /catalog/common_words.tsv}) is a frequency table from the open {@code wordfreq} package (Zipf scale, words with Zipf >= 3.5);
 * nothing here is a hand-written list of skills. Without the table only one- and two-letter names count as ambiguous.
 */
public final class Ambiguity {
    private Ambiguity() {}

    /** At or above: an ordinary word (go, design, security, project, access, word, team, testing). */
    public static final double ZIPF_COMMON = 4.5;
    /** At or above: known but distinctive enough that a capital letter is evidence (swift, rust, spark, java, python, react). */
    public static final double ZIPF_FAMILIAR = 3.5;

    private static final class Holder {
        static final Map<String, Double> ZIPF = load();

        private static Map<String, Double> load() {
            Map<String, Double> table = new HashMap<>();
            try (InputStream in = Ambiguity.class.getResourceAsStream("/catalog/common_words.tsv")) {
                if (in == null) return table;
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                for (String line; (line = reader.readLine()) != null; ) {
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int tab = line.indexOf('\t');
                    if (tab < 0) continue;
                    try { table.put(line.substring(0, tab), Double.parseDouble(line.substring(tab + 1).trim())); } catch (NumberFormatException ignored) { /* skip a bad row */ }
                }
            } catch (IOException e) {
                // without the table nothing is treated as ambiguous except one- and two-letter names
            }
            return table;
        }
    }

    /** 0 = distinctive (docker, kubernetes, mysql), 1 = familiar word (needs a capital or a list), 2 = everyday word or 1-2 letters. */
    public static int tier(String token) {
        String t = token.toLowerCase(Locale.ROOT);
        if (t.length() <= 2) return 2;
        double value = Holder.ZIPF.getOrDefault(t, 0.0);
        if (value >= ZIPF_COMMON) return 2;
        if (value >= ZIPF_FAMILIAR) return 1;
        return 0;
    }
}
