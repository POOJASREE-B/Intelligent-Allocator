package com.intelligentallocator.util;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text normalisation shared by the catalogue importer, the skill index and the matcher. The same functions run on both sides of every
 * comparison, which is what makes matching consistent ("Node.js", "node js" and "NodeJS" share one key).
 */
public final class TextNorm {
    private TextNorm() {}

    private static final Pattern COMBINING = Pattern.compile("\\p{M}+");
    private static final Pattern CPLUSPLUS = Pattern.compile("c\\+\\+");
    private static final Pattern CSHARP = Pattern.compile("(?<![a-z0-9])c#");
    private static final Pattern FSHARP = Pattern.compile("(?<![a-z0-9])f#");
    private static final Pattern DOTNET = Pattern.compile("\\.net(?![a-z0-9])");
    private static final Pattern TOKEN = Pattern.compile("[a-z0-9]+");
    private static final Pattern PARENTHETICAL = Pattern.compile("\\s*\\([^)]*\\)");
    private static final Pattern VOWEL = Pattern.compile("[aeiouy]");
    private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f\\x7f\\u200b-\\u200f\\u202a-\\u202e\\u2060-\\u2064\\ufeff]");

    public static final Set<String> STOPWORDS = Set.of((
        "a an and are as at be by for from has have in into is it its of on or that the their this to was were will with "
      + "within without using use used uses able ability including etc across over under per via your you we our they them "
      + "such than then these those who whom which while also can may should would could not no").split(" "));

    /** Lower-case and strip accents. */
    public static String fold(String text) {
        if (text == null) return "";
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFKD);
        return COMBINING.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
    }

    /** Word tokens with accents folded and symbols like C++ / C# / .NET kept as words. */
    public static List<String> tokens(String text) {
        String t = fold(text);
        t = CPLUSPLUS.matcher(t).replaceAll(" cplusplus ");
        t = CSHARP.matcher(t).replaceAll(" csharp ");
        t = FSHARP.matcher(t).replaceAll(" fsharp ");
        t = DOTNET.matcher(t).replaceAll(" dotnet ");
        List<String> out = new ArrayList<>();
        Matcher m = TOKEN.matcher(t);
        while (m.find()) out.add(m.group());
        return out;
    }

    private static final Pattern CPLUSPLUS_CASED = Pattern.compile("(?i)c\\+\\+");
    private static final Pattern CSHARP_CASED = Pattern.compile("(?<![A-Za-z0-9])(?i:c)#");
    private static final Pattern FSHARP_CASED = Pattern.compile("(?<![A-Za-z0-9])(?i:f)#");
    private static final Pattern DOTNET_CASED = Pattern.compile("(?i)\\.net(?![A-Za-z0-9])");
    private static final Pattern TOKEN_CASED = Pattern.compile("[A-Za-z0-9]+");

    /** Whether each token of {@link #tokens} starts with a capital letter in the original text, in the same order and of the same length. */
    public static List<Boolean> capitals(String text) {
        String t = text == null ? "" : COMBINING.matcher(Normalizer.normalize(text, Normalizer.Form.NFKD)).replaceAll("");
        t = CPLUSPLUS_CASED.matcher(t).replaceAll(" Cplusplus ");
        t = CSHARP_CASED.matcher(t).replaceAll(" Csharp ");
        t = FSHARP_CASED.matcher(t).replaceAll(" Fsharp ");
        t = DOTNET_CASED.matcher(t).replaceAll(" Dotnet ");
        List<Boolean> out = new ArrayList<>();
        Matcher m = TOKEN_CASED.matcher(t);
        while (m.find()) out.add(Character.isUpperCase(m.group().charAt(0)));
        return out;
    }

    /** Spaces and punctuation removed: "Spring Boot", "spring-boot" and "SpringBoot" share one key. */
    public static String compactKey(String text) {
        return String.join("", tokens(text));
    }

    /** "Java (computer programming)" -> "Java". */
    public static String stripParenthetical(String label) {
        String stripped = PARENTHETICAL.matcher(label).replaceAll("").trim();
        return stripped.isEmpty() ? label : stripped;
    }

    /** A deliberately tiny suffix stripper, applied identically to catalogue labels and to free text. */
    public static String stem(String token) {
        if (token.length() <= 3 || token.chars().allMatch(Character::isDigit)) return token;
        int n = token.length();
        if (token.endsWith("ies") && n > 4) token = token.substring(0, n - 3) + "y";
        else if (token.endsWith("sses")) token = token.substring(0, n - 2);
        else if (token.endsWith("es") && n > 4 && !endsWithAny(token, "ses", "xes", "zes")) token = token.substring(0, n - 1);
        else if (token.endsWith("s") && !endsWithAny(token, "ss", "us", "is")) token = token.substring(0, n - 1);
        for (String suffix : new String[] {"ing", "ed"}) {
            if (token.endsWith(suffix)) {
                String base = token.substring(0, token.length() - suffix.length());
                if (base.length() >= 3 && VOWEL.matcher(base).find()) token = base;
                break;
            }
        }
        if (token.endsWith("e") && token.length() > 3) token = token.substring(0, token.length() - 1);
        return token;
    }

    public static List<String> stemmedTokens(String text) {
        List<String> out = new ArrayList<>();
        for (String t : tokens(text)) out.add(stem(t));
        return out;
    }

    /** NFC, no control / zero-width / bidi-override characters (NUL breaks MySQL and logs); newlines and tabs are kept. */
    public static String clean(String value) {
        if (value == null) return null;
        return CONTROL.matcher(Normalizer.normalize(value, Normalizer.Form.NFC)).replaceAll("");
    }

    private static boolean endsWithAny(String s, String... suffixes) {
        for (String x : suffixes) if (s.endsWith(x)) return true;
        return false;
    }
}
