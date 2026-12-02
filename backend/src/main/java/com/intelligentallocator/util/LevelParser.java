package com.intelligentallocator.util;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns whatever an employee types about their level into a 1-5 score: a number, a word, a score out of N, a percentage, a CEFR grade
 * or years of experience. The mappings are documented design decisions (no dataset defines them); the parser never guesses silently -
 * input it cannot understand is rejected with an explanation (see {@link #interpret} for the forgiving variant).
 */
public final class LevelParser {
    private LevelParser() {}

    public static final int DEFAULT_LEVEL = 3;
    public static final Map<Integer, String> LEVEL_LABELS = Map.of(1, "Novice", 2, "Beginner", 3, "Intermediate", 4, "Advanced", 5, "Expert");

    public record ParsedLevel(int level, Double years, String how, boolean assumed) {}

    private static final Map<String, Integer> WORDS = new LinkedHashMap<>();
    private static final Map<String, Integer> CEFR = Map.of("a1", 1, "a2", 2, "b1", 3, "b2", 4, "c1", 4, "c2", 5);
    private static final Pattern YEARS = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*\\+?\\s*(years?|yrs?|y|months?|mos?|m)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern FRACTION = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(?:/|out of)\\s*(\\d+(?:[.,]\\d+)?)");
    private static final Pattern PERCENT = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*%");
    private static final Pattern NUMBER = Pattern.compile("^\\s*(\\d+(?:[.,]\\d+)?)\\s*(?:stars?|\\*)?\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CEFR_GRADE = Pattern.compile("(?<![a-z0-9])([abc][12])(?![a-z0-9])");
    private static final Pattern NEGATION = Pattern.compile("(?<![a-z])(not|no|never|hardly|barely)(?![a-z])");
    private static final Pattern TYPO_TOKEN = Pattern.compile("[a-z]{4,}");

    static {
        put(1, "novice", "fundamental", "fundamentals", "basic", "basics", "starter", "learning", "awareness");
        put(2, "beginner", "elementary", "limited", "junior", "entry");
        put(3, "intermediate", "competent", "working", "moderate", "average", "proficient", "mid", "good");
        put(4, "advanced", "skilled", "strong", "senior", "experienced", "high", "very good");
        put(5, "expert", "master", "mastery", "specialist", "lead", "guru", "authority", "excellent");
    }

    private static void put(int level, String... words) { for (String w : words) WORDS.put(w, level); }

    public static ParsedLevel parse(Object raw) {
        if (raw == null || (raw instanceof String s && s.isBlank())) {
            throw new IllegalArgumentException("Please describe your level (for example 'advanced', '4', '8/10' or '3 years').");
        }
        String text = String.valueOf(raw).trim();
        String lowered = text.toLowerCase(Locale.ROOT);

        Double years = null;
        Matcher ym = YEARS.matcher(lowered);
        if (ym.find()) {
            double value = num(ym.group(1));
            years = ym.group(2).startsWith("m") ? value / 12 : value;
            years = Math.round(years * 100.0) / 100.0;
        }

        // 1. explicit words win ("advanced, 5 years" -> advanced). Several words ("intermediate to advanced") are averaged.
        List<Map.Entry<String, Integer>> found = new ArrayList<>();
        String remaining = lowered;
        List<String> phrases = new ArrayList<>(WORDS.keySet());
        phrases.sort(Comparator.comparingInt(String::length).reversed());
        for (String phrase : phrases) {
            Pattern p = Pattern.compile("(?<![a-z])" + Pattern.quote(phrase) + "(?![a-z])");
            if (p.matcher(remaining).find()) {
                found.add(Map.entry(phrase, WORDS.get(phrase)));
                remaining = p.matcher(remaining).replaceAll(" ");
            }
        }
        if (found.isEmpty()) {                                     // typos: "expret", "intermedate"
            List<String> singles = WORDS.keySet().stream().filter(w -> !w.contains(" ") && w.length() >= 4).toList();
            Matcher tm = TYPO_TOKEN.matcher(lowered);
            while (tm.find()) {
                String close = closest(tm.group(), singles, 0.82);
                if (close != null) found.add(Map.entry(close, WORDS.get(close)));
            }
        }
        if (!found.isEmpty() && !NEGATION.matcher(lowered).find()) {
            double avg = found.stream().mapToInt(Map.Entry::getValue).sum() / (double) found.size();
            int level = clamp((int) Math.floor(avg + 0.5));
            String shown = String.join(" / ", found.stream().map(Map.Entry::getKey).distinct().toList());
            return new ParsedLevel(level, years, "read '" + shown + "' as " + LEVEL_LABELS.get(level).toLowerCase(Locale.ROOT) + " (" + level + "/5)", false);
        }

        // 2. score out of N, percentage, plain number
        Matcher fm = FRACTION.matcher(lowered);
        if (fm.find()) {
            double top = num(fm.group(2));
            if (top <= 0) throw new IllegalArgumentException("A score needs a positive maximum, like 7/10.");
            double value = Math.min(num(fm.group(1)), top);
            int level = scaleToFive(value / top);
            return new ParsedLevel(level, years, "scaled " + fm.group(1) + "/" + fm.group(2) + " to " + level + "/5", false);
        }
        Matcher pm = PERCENT.matcher(lowered);
        if (pm.find()) {
            int level = scaleToFive(Math.min(num(pm.group(1)), 100) / 100);
            return new ParsedLevel(level, years, "scaled " + pm.group(1) + "% to " + level + "/5", false);
        }
        Matcher nm = NUMBER.matcher(lowered);
        if (nm.find()) {
            double value = num(nm.group(1));
            if (value <= 0) throw new IllegalArgumentException("A level must be greater than zero.");
            if (value <= 5) {
                int level = clamp((int) Math.floor(value + 0.5));
                return new ParsedLevel(level, years, "read " + nm.group(1) + " as " + level + " out of 5", false);
            }
            if (value <= 10) {
                int level = scaleToFive(value / 10);
                return new ParsedLevel(level, years, "read " + nm.group(1) + " as a score out of 10 -> " + level + "/5", false);
            }
            if (value <= 100) {
                int level = scaleToFive(value / 100);
                return new ParsedLevel(level, years, "read " + nm.group(1) + " as a percentage -> " + level + "/5", false);
            }
            throw new IllegalArgumentException("That number is too large to be a level. Use 1-5, a score like 7/10, or a percentage.");
        }

        // 3. CEFR grade (language skills)
        Matcher cm = CEFR_GRADE.matcher(lowered);
        if (cm.find()) {
            int level = CEFR.get(cm.group(1));
            return new ParsedLevel(level, years, "read CEFR " + cm.group(1).toUpperCase(Locale.ROOT) + " as " + level + "/5", false);
        }

        // 4. only years of experience given
        if (years != null) {
            int level = levelFromYears(years);
            return new ParsedLevel(level, years, "estimated " + level + "/5 from " + fmt(years) + " year(s) of experience", false);
        }
        throw new IllegalArgumentException("Could not understand the level '" + text + "'. Use a number 1-5, a word (beginner, intermediate, "
            + "advanced, expert), a score like 7/10 or 80%, a CEFR grade like B2, or years of experience like '3 years'.");
    }

    /** Like {@link #parse}, but never fails: unreadable or missing input becomes Intermediate and is flagged {@code assumed}. */
    public static ParsedLevel interpret(Object raw) {
        try {
            return parse(raw);
        } catch (IllegalArgumentException ex) {
            boolean blank = raw == null || (raw instanceof String s && s.isBlank());
            String text = blank ? "" : String.valueOf(raw).trim();
            String why = blank ? "No level given" : "Could not read '" + (text.length() > 60 ? text.substring(0, 60) : text) + "' as a level";
            return new ParsedLevel(DEFAULT_LEVEL, null, why + ", so Intermediate (" + DEFAULT_LEVEL + "/5) is assumed - set your own level any time", true);
        }
    }

    public static int levelFromYears(double years) {
        if (years < 1) return 1;
        if (years < 3) return 2;
        if (years < 5) return 3;
        if (years < 8) return 4;
        return 5;
    }

    private static int scaleToFive(double fraction) { return clamp((int) Math.floor(fraction * 5 + 0.5)); }
    private static int clamp(int v) { return Math.max(1, Math.min(5, v)); }
    private static double num(String s) { return Double.parseDouble(s.replace(',', '.')); }
    private static String fmt(double d) { return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d); }

    /** Best candidate whose similarity ratio (2 * LCS / total length, close to difflib's) reaches the cutoff. */
    private static String closest(String token, List<String> candidates, double cutoff) {
        String best = null;
        double bestRatio = cutoff;
        for (String c : candidates) {
            double r = 2.0 * lcs(token, c) / (token.length() + c.length());
            if (r >= bestRatio) { bestRatio = r; best = c; }
        }
        return best;
    }

    private static int lcs(String a, String b) {
        int[][] dp = new int[a.length() + 1][b.length() + 1];
        for (int i = 1; i <= a.length(); i++)
            for (int j = 1; j <= b.length(); j++)
                dp[i][j] = a.charAt(i - 1) == b.charAt(j - 1) ? dp[i - 1][j - 1] + 1 : Math.max(dp[i - 1][j], dp[i][j - 1]);
        return dp[a.length()][b.length()];
    }
}
