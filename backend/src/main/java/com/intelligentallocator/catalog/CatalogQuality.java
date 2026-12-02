package com.intelligentallocator.catalog;

import com.intelligentallocator.domain.SkillKind;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Quality gate for the computing scope: what is left after the datasets have been read and scoped, before anything is stored.
 *
 * <p>Found by reading every one of the ~1,450 scoped names (docs/DECISIONS.md). Each stage removes one kind of defect:
 * <ol>
 *   <li><b>Competence statements.</b> ESCO's "skill" entries are tasks written as verb phrases ("utilise machine learning", "use CAD for soles").
 *       A CV lists the thing ("machine learning"), not the task. Such an entry is folded into the skill it is about (its wording stays as an alias,
 *       so a CV that uses the ESCO phrase still finds the skill) or, when no such skill exists, leaves the scope.</li>
 *   <li><b>Not computing.</b> ESCO's digital group also lists sector software and hardware (astrology, aquaculture, footwear CAD, tote rooms);
 *       O*NET's categories include education and business products; GitHub's Explore has game genres. A short, written-out list of patterns.</li>
 *   <li><b>Generic product classes.</b> O*NET names classes of software ("Data entry software") that nobody lists on a CV. An everyday word plus
 *       "software" is dropped; a brand plus "software" ("Informatica software") keeps the brand.</li>
 *   <li><b>Long forms.</b> "Amazon Web Services AWS software" is also known as "Amazon Web Services" and "AWS".</li>
 *   <li><b>Duplicates.</b> One concept under several spellings or datasets ("optimisation" / "optimization", "algorithm" / "algorithms") becomes one
 *       skill that carries every spelling as an alias.</li>
 * </ol>
 * Everything is deterministic and uses only the names, the dataset flags and the word-frequency table. The two hand-written lists
 * ({@link #NOT_COMPUTING} here, the Explore exclusion in the importer) are the weakest part: patterns found by reading this data, which new data could outgrow.
 */
public final class CatalogQuality {
    private CatalogQuality() {}

    private static final int CI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    /** The verbs ESCO uses to start a competence statement. Not a list of skills. */
    private static final Set<String> STATEMENT_VERBS = Set.of((
        "acquire add adjust administer align analyse analyze apply assemble assess assist attend automate balance browse build "
      + "check collaborate collect colour color communicate compile conduct configure control convert coordinate create creatively customise customize "
      + "debug define demonstrate deploy design determine develop digitise digitize do document draw edit enhance ensure establish evaluate execute "
      + "explain follow forecast gather handle have identify implement improve innovate inspect install integrate interact interpret maintain manage "
      + "migrate model monitor normalise normalize operate optimise optimize outline output participate perform plan prepare process program promote "
      + "propose protect provide put record recommend remove render replicate report rig run scan search select set share simulate solve store "
      + "supervise support synchronise synchronize teach tend test transfer translate troubleshoot understand update upgrade use utilise utilize "
      + "verify work write").split("\\s+"));

    /** An unmatched statement is kept, renamed to what it is about, only when that object is a short technical noun phrase ending in a computing head noun. */
    private static final Pattern TECH_HEADS = Pattern.compile("(programming|testing|refactoring|cleansing|reduction|intelligence|constructs|exploits|conventions|rules|review)$|^(recommender systems|software libraries)$", CI);
    private static final Pattern LEADING_PREP = Pattern.compile("^(to|with|in|on|for|through|from|about)\\s+", CI);
    private static final Pattern ARTICLES = Pattern.compile("^(a|an|the|your|our|computer|different)\\s+", CI);
    private static final Pattern OBJECT_TAILS = Pattern.compile("\\s+(software|techniques|technique|tools|tool|systems|system|applications|programs)$", CI);
    private static final Pattern CONJUNCTIONS = Pattern.compile("\\b(and|or|for|of the|specific|specialised)\\b", CI);

    /** Sector products and hardware that ESCO / O*NET file under digital or IT but that are not computing skills. */
    public static final Pattern NOT_COMPUTING = Pattern.compile(
        "astrolog|aquaculture|tote room|museum|food waste|tourism|\\bsmart city|vehicle-to-everything|meter reading|microchip|printed circuit|"
      + "hardware (materials|industry)|call-centre|driver assist|\\bATM systems|core banking|trading software|footwear|\\bsoles\\b|\\bheels\\b|\\blasts\\b|"
      + "donor|chromatograph|clinical trial|\\bhealth\\b|medical|nursing|patient|agricultur|law management|westlaw|lexisnexis|xactimate|yardi|"
      + "workforce now|student information|property management|practice management|recordkeeping|archivists|quicken|sage 50|"
      + "edmodo|schoology|turnitin|blackboard|libguides|\\b(absorb|sakai|lams|engrade|grovo|litmos|wizIQ|taleo|brightspace)\\b|"
      + "national crime information|orion law|amadeus|\\bcrs\\b|automatic control system|hybrid control systems|"
      + "obsolete|laboratory|transport problems|virtual reality travelling|augmented reality.*(travel|customer)|mouth movement|negatives|"
      + "video tape|uncut|scribbles|digital intermediate|navigation publications|\\bCNC\\b|computer numerical control|home alarm|"
      + "biomedical|moving images|photograph|recorded sound|\\bphotos\\b|audio reproduction|audio editing|captioning|authoring software|"
      + "desktop publishing|graphics editor|creative suite|adobe (illustrator|photoshop|acrobat)|capture one|sketchbook|synfig|stylus|gimp|"
      + "\\bbeat-em-up\\b|escape-the-room|tower-defense|hack-and-slash|geometry dash|retrocomputing|\\bfax\\b|linkedin|dropbox|^google$|quick look", CI);

    private static final Pattern ACRONYM = Pattern.compile("^(?<name>.+?)\\s+(?<acro>[A-Z][A-Z0-9/#+.\\-]{1,9})$");
    private static final Pattern TRAILING_CLASS = Pattern.compile("\\s+(software|system software|systems software)$", CI);
    private static final Set<String> STOP = Set.of("for", "of", "and", "the", "in", "to", "a", "an");
    private static final Pattern FOLD_TOKEN = Pattern.compile("[a-z0-9+#]+");
    private static final Pattern ISE = Pattern.compile("is(e|es|ed|ing)$");

    /** A spelling-insensitive key: lower case, British -> American -ise/-isation, plural -s removed, punctuation ignored. */
    public static String foldKey(String text) {
        Matcher tokens = FOLD_TOKEN.matcher(text.toLowerCase(Locale.ROOT).replace("&", " and "));
        List<String> out = new ArrayList<>();
        while (tokens.find()) {
            String word = tokens.group().replaceAll("isation(s)?$", "ization");
            Matcher m = ISE.matcher(word);
            if (m.find()) word = word.substring(0, m.start()) + "iz" + m.group(1);
            if (word.length() > 3 && word.endsWith("s") && !(word.endsWith("ss") || word.endsWith("us") || word.endsWith("is"))) word = word.substring(0, word.length() - 1);
            out.add(word);
        }
        return String.join(" ", out);
    }

    private static List<String> alnumWords(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("[A-Za-z0-9]+").matcher(text);
        while (m.find()) out.add(m.group());
        return out;
    }

    /** CSS for "Cascading style sheets", VBA for "Microsoft Visual Basic for Applications". Not "MQ" for "IBM WebSphere" or "MVC" for "Microsoft ASP.NET Core". */
    static boolean isAcronym(String name, String acro) {
        String letters = acro.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        List<String> words = alnumWords(name);
        if (letters.length() < 2) return false;
        for (int start = 0; start < words.size(); start++) {
            List<String> tail = new ArrayList<>();
            for (String w : words.subList(start, words.size())) if (!STOP.contains(w.toLowerCase(Locale.ROOT))) tail.add(w);
            StringBuilder initials = new StringBuilder();
            for (String w : tail) initials.append(Character.toLowerCase(w.charAt(0)));
            if (initials.toString().equals(letters)) return true;
            if (letters.length() >= 4 && !tail.isEmpty() && Character.toLowerCase(tail.get(0).charAt(0)) == letters.charAt(0)) {
                StringBuilder text = new StringBuilder();
                for (String w : tail) text.append(w.toLowerCase(Locale.ROOT));
                int at = 0;
                for (int i = 0; i < text.length(); i++) if (at < letters.length() && text.charAt(i) == letters.charAt(at)) at++;
                if (at == letters.length()) return true;
            }
        }
        return false;
    }

    /** {name, acronym} when the label is "&lt;name&gt; &lt;ACRONYM&gt;" with a real acronym, else null. */
    static String[] longForm(String label) {
        Matcher m = ACRONYM.matcher(TRAILING_CLASS.matcher(label).replaceAll("").strip());
        if (m.matches() && m.group("name").split("\\s+").length >= 2 && isAcronym(m.group("name"), m.group("acro"))) return new String[] {m.group("name"), m.group("acro")};
        return null;
    }

    /** "utilise machine learning" -> "machine learning"; null when the label is not a verb-first statement. */
    static String objectOf(String label) {
        String[] words = label.split("\\s+");
        if (words.length < 2) return null;
        String verb = words[0].toLowerCase(Locale.ROOT);
        if (verb.endsWith(",")) verb = verb.substring(0, verb.length() - 1);
        if (!STATEMENT_VERBS.contains(verb)) return null;
        String rest = String.join(" ", java.util.Arrays.copyOfRange(words, 1, words.length));
        rest = ARTICLES.matcher(rest).replaceFirst("");
        return rest.isEmpty() ? null : rest;
    }

    /** What the gate did, and which drafts were merged into which (the importer moves the occupation links of the removed one to the kept one). */
    public record Outcome(Map<String, Integer> stats, List<CatalogImporter.Draft[]> merges) {}

    private static String capitalise(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1); }

    public static Outcome apply(List<CatalogImporter.Draft> drafts) {
        Map<String, Integer> stats = new LinkedHashMap<>();
        for (String k : new String[] {"statements_folded", "statements_renamed", "statements_dropped", "not_computing", "generic_classes", "long_forms", "duplicates"}) stats.put(k, 0);
        List<CatalogImporter.Draft[]> merges = new ArrayList<>();
        List<CatalogImporter.Draft> scoped = new ArrayList<>(drafts.stream().filter(d -> d.cs).toList());

        // 2. not computing (first, so a removed item can never become the target of a fold or a duplicate)
        for (CatalogImporter.Draft d : scoped) if (NOT_COMPUTING.matcher(d.label).find()) { d.cs = false; stats.merge("not_computing", 1, Integer::sum); }
        scoped = new ArrayList<>(scoped.stream().filter(d -> d.cs).toList());

        // 3. generic classes: everyday word(s) + "software" and nothing distinctive
        for (CatalogImporter.Draft d : scoped) {
            if (d.kind == SkillKind.TECHNOLOGY && TRAILING_CLASS.matcher(d.label).find()) {
                List<String> head = alnumLetters(TRAILING_CLASS.matcher(d.label).replaceAll(""));
                if (!TRAILING_CLASS.matcher(d.label).replaceAll("").isBlank() && head.stream().allMatch(w -> Ambiguity.tier(w) >= 1)) { d.cs = false; stats.merge("generic_classes", 1, Integer::sum); }
            }
        }
        scoped = new ArrayList<>(scoped.stream().filter(d -> d.cs).toList());

        // 4. long forms -> extra aliases
        for (CatalogImporter.Draft d : scoped) {
            String base = TRAILING_CLASS.matcher(d.label).replaceAll("").strip();
            if (!base.equals(d.label)) d.addAlias(base);
            String[] form = longForm(d.label);
            if (form != null) { d.addAlias(form[0]); d.addAlias(form[1]); stats.merge("long_forms", 1, Integer::sum); }
        }

        // 1. competence statements -> fold into the skill they are about
        Map<String, List<CatalogImporter.Draft>> byKey = new java.util.HashMap<>();
        for (CatalogImporter.Draft d : scoped) {
            if (d.kind == SkillKind.SKILL) continue;
            byKey.computeIfAbsent(foldKey(d.label), k -> new ArrayList<>()).add(d);
            for (String alias : new ArrayList<>(d.aliases.values())) byKey.computeIfAbsent(foldKey(alias), k -> new ArrayList<>()).add(d);
        }
        for (CatalogImporter.Draft d : scoped) {
            if (d.kind != SkillKind.SKILL || d.escoUri == null) continue;
            String obj = objectOf(d.label);
            if (obj == null) continue;
            CatalogImporter.Draft target = null;
            for (String key : new String[] {foldKey(obj), foldKey(OBJECT_TAILS.matcher(obj).replaceAll(""))}) {
                for (CatalogImporter.Draft t : byKey.getOrDefault(key, List.of())) if (t != d) { target = t; break; }
                if (target != null) break;
            }
            if (target != null) {
                target.addAlias(d.label);
                target.popularity = Math.max(target.popularity, d.popularity);
                merges.add(new CatalogImporter.Draft[] {target, d});
                stats.merge("statements_folded", 1, Integer::sum);
                d.cs = false;
            } else {
                String name = LEADING_PREP.matcher(obj).replaceFirst("").strip();
                name = name.replaceAll("^[ ,]+|[ ,]+$", "");
                int words = name.isEmpty() ? 0 : name.split("\\s+").length;
                if (words >= 2 && words <= 4 && TECH_HEADS.matcher(name).find() && !NOT_COMPUTING.matcher(name).find() && !CONJUNCTIONS.matcher(name).find()) {
                    d.addAlias(d.label);
                    d.label = capitalise(name);
                    d.kind = SkillKind.KNOWLEDGE;            // what the statement is about is knowledge, not a task
                    d.renamed = true;
                    stats.merge("statements_renamed", 1, Integer::sum);
                } else {
                    d.cs = false;
                    stats.merge("statements_dropped", 1, Integer::sum);
                }
            }
        }
        scoped = new ArrayList<>(scoped.stream().filter(d -> d.cs).toList());

        // 5. duplicates: same folded name (or the name without a trailing class word / the acronym of a long form)
        Map<String, List<CatalogImporter.Draft>> exact = new LinkedHashMap<>();
        for (CatalogImporter.Draft d : scoped) {
            exact.computeIfAbsent(foldKey(d.label), k -> new ArrayList<>()).add(d);
            exact.computeIfAbsent(foldKey(TRAILING_CLASS.matcher(d.label).replaceAll("")), k -> new ArrayList<>()).add(d);
        }
        Map<CatalogImporter.Draft, CatalogImporter.Draft> parent = new IdentityHashMap<>();
        for (CatalogImporter.Draft d : scoped) parent.put(d, d);
        for (List<CatalogImporter.Draft> group : exact.values()) for (int i = 1; i < group.size(); i++) join(parent, group.get(0), group.get(i));
        for (CatalogImporter.Draft d : scoped) {
            String[] form = longForm(d.label);
            if (form == null) continue;
            for (String key : new String[] {foldKey(form[1]), foldKey(form[0])}) {
                for (CatalogImporter.Draft other : exact.getOrDefault(key, List.of())) if (other != d) join(parent, d, other);
            }
        }
        Map<CatalogImporter.Draft, List<CatalogImporter.Draft>> clusters = new IdentityHashMap<>();
        List<CatalogImporter.Draft> clusterOrder = new ArrayList<>();
        for (CatalogImporter.Draft d : scoped) {
            CatalogImporter.Draft r = root(parent, d);
            if (!clusters.containsKey(r)) { clusters.put(r, new ArrayList<>()); clusterOrder.add(r); }
            clusters.get(r).add(d);
        }
        for (CatalogImporter.Draft r : clusterOrder) {
            List<CatalogImporter.Draft> members = clusters.get(r);
            if (members.size() < 2) continue;
            // the survivor is the best known, then the shortest, name; every other spelling becomes an alias of it
            CatalogImporter.Draft keep = members.get(0);
            for (CatalogImporter.Draft m : members) if (survivorRank(m).compareTo(survivorRank(keep)) < 0) keep = m;
            for (CatalogImporter.Draft d : members) {
                if (d == keep) continue;
                keep.addAlias(d.label);
                for (String text : d.aliases.values()) keep.addAlias(text);
                keep.popularity = Math.max(keep.popularity, d.popularity);
                keep.hot = keep.hot || d.hot;
                merges.add(new CatalogImporter.Draft[] {keep, d});
                d.cs = false;
                stats.merge("duplicates", 1, Integer::sum);
            }
        }
        return new Outcome(stats, merges);
    }

    private static List<String> alnumLetters(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("[A-Za-z]+").matcher(text);
        while (m.find()) out.add(m.group());
        return out;
    }

    /** Sort key (smaller wins): not a long form, no trailing class word, most popular, shortest name. */
    private static String survivorRank(CatalogImporter.Draft d) {
        return String.format("%d%d%010d%05d", longForm(d.label) != null ? 1 : 0, TRAILING_CLASS.matcher(d.label).find() ? 1 : 0, 1_000_000_000 - Math.min(d.popularity, 999_999_999), d.label.length());
    }

    private static CatalogImporter.Draft root(Map<CatalogImporter.Draft, CatalogImporter.Draft> parent, CatalogImporter.Draft d) {
        while (parent.get(d) != d) d = parent.get(d);
        return d;
    }

    private static void join(Map<CatalogImporter.Draft, CatalogImporter.Draft> parent, CatalogImporter.Draft a, CatalogImporter.Draft b) {
        CatalogImporter.Draft ra = root(parent, a), rb = root(parent, b);
        if (ra != rb) parent.put(rb, ra);
    }
}
