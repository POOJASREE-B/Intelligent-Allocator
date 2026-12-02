package com.intelligentallocator.catalog;

import com.intelligentallocator.util.TextNorm;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * In-memory index over the skills catalogue. Immutable once built, so it is shared by all request threads without locking.
 *
 * <ul>
 *   <li>{@link #search} autocomplete and "what did you mean": exact name, prefix, all-words, substring and fuzzy (character n-gram) matches</li>
 *   <li>{@link #resolve} one free-text skill name to ONE catalogue skill, or null when nothing is close enough</li>
 *   <li>{@link #extract} catalogue skills mentioned inside long text (CVs, certificates, problem descriptions)</li>
 *   <li>{@link #relatedness} data-derived similarity between two skills (see {@link CatalogImporter})</li>
 * </ul>
 *
 * The fuzzy layer is a TF-IDF vector over character 3- and 4-grams of the compact alias keys (the same technique as the Python
 * original, written out by hand so no ML library is needed in the JVM). Query n-grams that occur in more than 4% of aliases are skipped
 * when scoring, which bounds the cost of a query; the effect on the ranking of near-misses is small and the exact/prefix/words layers
 * do not use it.
 */
public final class SkillIndex {
    public static final int MAX_PHRASE_TOKENS = 8;
    /** Words people append to a product name; they carry no identity ("React JS" is "React"). */
    static final Set<String> NAMING_SUFFIXES = Set.of("js", "software", "framework", "library", "tool", "tools", "platform", "language", "lang");
    static final double FUZZY_MIN_COSINE = 0.45;
    public static final double RESOLVE_MIN_SCORE = 0.62;
    private static final double COMMON_GRAM_SHARE = 0.04;

    /** {@code cs}: inside the computing scope; only these can be searched or found in text, though every skill stays resolvable by id. */
    public record SkillInfo(long id, String label, String kind, String category, int popularity, boolean hot, String reuseLevel, boolean cs) {
        public SkillInfo(long id, String label, String kind, String category, int popularity, boolean hot, String reuseLevel) { this(id, label, kind, category, popularity, hot, reuseLevel, true); }
    }
    public record SkillHit(long id, String label, String kind, String category, double score, String matched, String matchedAlias) {}
    public record Mention(long skillId, String text, int count) {}
    public record Alias(long skillId, String alias) {}
    public record Relation(long a, long b, double strength) {}

    private record Best(double score, String how, int position) {}

    public final Map<Long, SkillInfo> skills = new HashMap<>();
    private final Map<Long, String> labelKey = new HashMap<>();

    private final String[] aliasText;
    private final long[] aliasSkill;
    private final String[] aliasKey;
    private final Map<String, List<Long>> keyMap = new HashMap<>();
    private final Map<List<String>, Long> phraseMap = new HashMap<>();
    private final Map<String, int[]> tokenIndex = new HashMap<>();
    private final String[] sortedKeys;
    private final int[] sortedPositions;

    // fuzzy layer
    private final Map<String, Integer> gramId = new HashMap<>();
    private final double[] gramIdf;
    private final int[][] postingDocs;
    private final float[][] postingWeights;

    private final Map<Long, Map<Long, Double>> neighbours = new HashMap<>();

    public SkillIndex(List<SkillInfo> skillList, List<Alias> aliases, List<Relation> relations) {
        for (SkillInfo s : skillList) {
            skills.put(s.id(), s);
            labelKey.put(s.id(), TextNorm.compactKey(s.label()));
        }
        List<Alias> usable = new ArrayList<>(aliases.size());
        // an alias of a skill outside the computing scope is not searchable and never found in text
        for (Alias a : aliases) if (skills.containsKey(a.skillId()) && skills.get(a.skillId()).cs() && !TextNorm.compactKey(a.alias()).isEmpty()) usable.add(a);
        int n = usable.size();
        aliasText = new String[n];
        aliasSkill = new long[n];
        aliasKey = new String[n];
        Map<String, List<Integer>> tokenPositions = new HashMap<>();
        for (int position = 0; position < n; position++) {
            Alias a = usable.get(position);
            String key = TextNorm.compactKey(a.alias());
            aliasText[position] = a.alias();
            aliasSkill[position] = a.skillId();
            aliasKey[position] = key;
            List<Long> owners = keyMap.computeIfAbsent(key, k -> new ArrayList<>(1));
            if (!owners.contains(a.skillId())) owners.add(a.skillId());
            List<String> words = TextNorm.stemmedTokens(a.alias());
            List<String> core = trimStopwords(words);
            if (!core.isEmpty() && core.size() <= MAX_PHRASE_TOKENS && !(core.size() == 1 && core.get(0).length() < 2 && !key.equals(labelKey.get(a.skillId())))) {   // "C" and "R" only as a skill's own name
                Long current = phraseMap.get(core);
                if (current == null || outranks(key, a.skillId(), current)) phraseMap.put(core, a.skillId());
            }
            for (String word : new HashSet<>(words)) {
                if (!TextNorm.STOPWORDS.contains(word)) tokenPositions.computeIfAbsent(word, w -> new ArrayList<>(2)).add(position);
            }
        }
        for (Map.Entry<String, List<Integer>> e : tokenPositions.entrySet()) {
            tokenIndex.put(e.getKey(), e.getValue().stream().mapToInt(Integer::intValue).toArray());
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, Comparator.comparing(i -> aliasKey[i]));
        sortedKeys = new String[n];
        sortedPositions = new int[n];
        for (int i = 0; i < n; i++) { sortedPositions[i] = order[i]; sortedKeys[i] = aliasKey[order[i]]; }

        // ---- fuzzy layer: TF-IDF over character 3- and 4-grams, l2-normalised, stored as an inverted index
        int[][] docGrams = new int[n][];
        int[][] docCounts = new int[n][];
        List<Integer> dfList = new ArrayList<>();
        for (int d = 0; d < n; d++) {
            Map<Integer, Integer> counts = new HashMap<>();
            for (String g : grams(aliasKey[d])) {
                Integer id = gramId.get(g);
                if (id == null) { id = gramId.size(); gramId.put(g, id); dfList.add(0); }
                counts.merge(id, 1, Integer::sum);
            }
            docGrams[d] = new int[counts.size()];
            docCounts[d] = new int[counts.size()];
            int k = 0;
            for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
                docGrams[d][k] = e.getKey();
                docCounts[d][k++] = e.getValue();
                dfList.set(e.getKey(), dfList.get(e.getKey()) + 1);
            }
        }
        int vocabulary = gramId.size();
        gramIdf = new double[vocabulary];
        int[] df = new int[vocabulary];
        for (int g = 0; g < vocabulary; g++) { df[g] = dfList.get(g); gramIdf[g] = Math.log((1.0 + n) / (1.0 + df[g])) + 1.0; }
        int[] fill = new int[vocabulary];
        postingDocs = new int[vocabulary][];
        postingWeights = new float[vocabulary][];
        for (int g = 0; g < vocabulary; g++) { postingDocs[g] = new int[df[g]]; postingWeights[g] = new float[df[g]]; }
        for (int d = 0; d < n; d++) {
            double norm = 0;
            double[] w = new double[docGrams[d].length];
            for (int k = 0; k < w.length; k++) {
                w[k] = (1.0 + Math.log(docCounts[d][k])) * gramIdf[docGrams[d][k]];
                norm += w[k] * w[k];
            }
            norm = Math.sqrt(norm);
            for (int k = 0; k < w.length; k++) {
                int g = docGrams[d][k];
                postingDocs[g][fill[g]] = d;
                postingWeights[g][fill[g]++] = (float) (w[k] / norm);
            }
            docGrams[d] = null;
            docCounts[d] = null;
        }

        for (Relation r : relations) {
            neighbours.computeIfAbsent(r.a(), k -> new HashMap<>()).merge(r.b(), r.strength(), Math::max);
            neighbours.computeIfAbsent(r.b(), k -> new HashMap<>()).merge(r.a(), r.strength(), Math::max);
        }
    }

    private boolean outranks(String key, long candidate, long current) {
        boolean candLabel = key.equals(labelKey.get(candidate));
        boolean curLabel = key.equals(labelKey.get(current));
        if (candLabel != curLabel) return candLabel;
        return skills.get(candidate).popularity() > skills.get(current).popularity();
    }

    private static List<String> grams(String key) {
        List<String> out = new ArrayList<>();
        for (int size = 3; size <= 4; size++) for (int i = 0; i + size <= key.length(); i++) out.add(key.substring(i, i + size));
        return out;
    }

    private static List<String> trimStopwords(List<String> words) {
        int start = 0, end = words.size();
        while (start < end && TextNorm.STOPWORDS.contains(words.get(start))) start++;
        while (end > start && TextNorm.STOPWORDS.contains(words.get(end - 1))) end--;
        return List.copyOf(words.subList(start, end));
    }

    public int size() { return skills.size(); }

    // ------------------------------------------------------------------------------------------------ relatedness
    public double relatedness(long a, long b) {
        if (a == b) return 1.0;
        Map<Long, Double> row = neighbours.get(a);
        return row == null ? 0.0 : row.getOrDefault(b, 0.0);
    }

    public Map<Long, Double> neighboursOf(long skillId) { return neighbours.getOrDefault(skillId, Map.of()); }

    public record Related(SkillInfo skill, double strength) {}

    public List<Related> relatedSkills(long skillId, int limit) {
        return neighboursOf(skillId).entrySet().stream()
            .sorted((x, y) -> Double.compare(y.getValue(), x.getValue()))
            .limit(limit)
            .filter(e -> skills.containsKey(e.getKey()) && skills.get(e.getKey()).cs())
            .map(e -> new Related(skills.get(e.getKey()), e.getValue()))
            .toList();
    }

    // ------------------------------------------------------------------------------------------------ search
    public List<SkillHit> search(String query, int limit, Set<String> kinds) {
        String key = TextNorm.compactKey(query);
        if (key.length() < 2) return List.of();
        List<SkillHit> hits = searchKey(query, key, limit, kinds);
        if (hits.isEmpty() || hits.get(0).score() < 0.9) {
            // "react js" / "reactjs" / "docker software": drop the naming suffix and accept only an exact name
            List<String> shortened = new ArrayList<>();
            List<String> words = new ArrayList<>(TextNorm.tokens(query));
            while (words.size() > 1 && NAMING_SUFFIXES.contains(words.get(words.size() - 1))) {
                words.remove(words.size() - 1);
                shortened.add(String.join("", words));
            }
            List<String> suffixes = new ArrayList<>(NAMING_SUFFIXES);
            suffixes.sort((a, b) -> b.length() - a.length());
            for (String suffix : suffixes) {
                if (key.endsWith(suffix) && key.length() - suffix.length() >= 3) shortened.add(key.substring(0, key.length() - suffix.length()));
            }
            for (String shorterKey : shortened) {
                List<SkillHit> shorter = searchKey(shorterKey, shorterKey, limit, kinds);
                if (!shorter.isEmpty() && shorter.get(0).score() >= 0.97) return shorter;
            }
        }
        return hits;
    }

    public List<SkillHit> search(String query, int limit) { return search(query, limit, null); }

    private List<SkillHit> searchKey(String query, String key, int limit, Set<String> kinds) {
        Map<Long, Best> best = new LinkedHashMap<>();
        // exact
        int low = lowerBound(key);
        for (int i = low; i < sortedKeys.length && sortedKeys[i].equals(key); i++) {
            int position = sortedPositions[i];
            long id = aliasSkill[position];
            offer(best, kinds, id, key.equals(labelKey.get(id)) ? 1.0 : 0.97, "exact", position);
        }
        // prefix
        int high = lowerBound(key + "￿");
        for (int i = low; i < Math.min(high, low + 400); i++) {
            int position = sortedPositions[i];
            double ratio = (double) key.length() / aliasKey[position].length();
            offer(best, kinds, aliasSkill[position], 0.80 + 0.15 * ratio, "prefix", position);
        }
        // all query words present
        List<String> words = new ArrayList<>();
        for (String t : TextNorm.tokens(query)) if (!TextNorm.STOPWORDS.contains(t)) words.add(TextNorm.stem(t));
        if (!words.isEmpty()) {
            Set<Integer> candidates = null;
            for (String word : words) {
                int[] found = tokenIndex.get(word);
                if (found == null) { candidates = Set.of(); break; }
                Set<Integer> foundSet = new HashSet<>();
                for (int p : found) foundSet.add(p);
                if (candidates == null) candidates = foundSet; else { candidates = new HashSet<>(candidates); candidates.retainAll(foundSet); }
            }
            int taken = 0;
            if (candidates != null) {
                for (int position : candidates) {
                    if (taken++ >= 400) break;
                    double ratio = Math.min(1.0, (double) words.size() / Math.max(1, TextNorm.tokens(aliasText[position]).size()));
                    offer(best, kinds, aliasSkill[position], 0.70 + 0.2 * ratio, "words", position);
                }
            }
        }
        // substring of a longer name
        if (best.size() < limit && key.length() >= 4) {
            for (int position = 0; position < aliasKey.length; position++) {
                String ak = aliasKey[position];
                if (ak.contains(key) && !ak.equals(key) && !ak.startsWith(key)) {
                    offer(best, kinds, aliasSkill[position], 0.60 + 0.25 * key.length() / ak.length(), "contains", position);
                    if (best.size() >= limit * 6) break;
                }
            }
        }
        // fuzzy
        if (best.size() < limit && key.length() >= 3) fuzzy(best, kinds, key);

        List<Map.Entry<Long, Best>> ranked = new ArrayList<>(best.entrySet());
        ranked.sort(Comparator.<Map.Entry<Long, Best>>comparingDouble(e -> -(round3(e.getValue().score()) + round3(bonus(e.getKey()))))
            .thenComparing(e -> skills.get(e.getKey()).label()));
        List<SkillHit> hits = new ArrayList<>();
        for (Map.Entry<Long, Best> e : ranked.subList(0, Math.min(limit, ranked.size()))) {
            SkillInfo info = skills.get(e.getKey());
            String alias = aliasText[e.getValue().position()];
            boolean same = TextNorm.compactKey(alias).equals(TextNorm.compactKey(info.label()));
            hits.add(new SkillHit(info.id(), info.label(), info.kind(), info.category(), round3(e.getValue().score()), e.getValue().how(), same ? null : alias));
        }
        return hits;
    }

    private double bonus(long skillId) { return 0.08 * Math.min(1.0, Math.log1p(skills.get(skillId).popularity()) / Math.log1p(200)); }

    private static double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }

    private void offer(Map<Long, Best> best, Set<String> kinds, long skillId, double score, String how, int position) {
        SkillInfo info = skills.get(skillId);
        if (kinds != null && !kinds.isEmpty() && !kinds.contains(info.kind())) return;
        Best current = best.get(skillId);
        if (current == null || score > current.score()) best.put(skillId, new Best(score, how, position));
    }

    private void fuzzy(Map<Long, Best> best, Set<String> kinds, String key) {
        Map<Integer, Integer> counts = new HashMap<>();
        for (String g : grams(key)) {
            Integer id = gramId.get(g);
            if (id != null) counts.merge(id, 1, Integer::sum);
        }
        if (counts.isEmpty()) return;
        double norm = 0;
        Map<Integer, Double> query = new HashMap<>();
        for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
            double w = (1.0 + Math.log(e.getValue())) * gramIdf[e.getKey()];
            query.put(e.getKey(), w);
            norm += w * w;
        }
        norm = Math.sqrt(norm);
        int commonLimit = (int) Math.max(50, COMMON_GRAM_SHARE * aliasKey.length);
        Map<Integer, Double> scores = new HashMap<>();
        for (Map.Entry<Integer, Double> q : query.entrySet()) {
            int[] docs = postingDocs[q.getKey()];
            if (docs.length > commonLimit) continue;
            float[] weights = postingWeights[q.getKey()];
            double qw = q.getValue() / norm;
            for (int i = 0; i < docs.length; i++) scores.merge(docs[i], qw * weights[i], Double::sum);
        }
        scores.entrySet().stream().sorted((x, y) -> Double.compare(y.getValue(), x.getValue())).limit(60).forEach(e -> {
            if (e.getValue() >= FUZZY_MIN_COSINE) offer(best, kinds, aliasSkill[e.getKey()], 0.9 * e.getValue(), "fuzzy", e.getKey());
        });
    }

    private int lowerBound(String key) {
        int lo = 0, hi = sortedKeys.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sortedKeys[mid].compareTo(key) < 0) lo = mid + 1; else hi = mid;
        }
        return lo;
    }

    public SkillHit resolve(String text) {
        List<SkillHit> hits = search(text, 3, null);
        return !hits.isEmpty() && hits.get(0).score() >= RESOLVE_MIN_SCORE ? hits.get(0) : null;
    }

    // ------------------------------------------------------------------------------------------------ extract
    /** Greedy longest-phrase matching of catalogue names against free text. */
    public List<Mention> extract(String text, Set<String> excludeReuse, int minSingleLen) {
        List<String> raw = TextNorm.tokens(text);
        List<String> stems = new ArrayList<>(raw.size());
        for (String t : raw) stems.add(TextNorm.stem(t));
        Map<Long, Object[]> found = new LinkedHashMap<>();
        int i = 0, n = stems.size();
        while (i < n) {
            boolean matched = false;
            for (int length = Math.min(MAX_PHRASE_TOKENS, n - i); length >= 1; length--) {
                List<String> key = stems.subList(i, i + length);
                Long skillId = phraseMap.get(key);
                if (skillId == null) continue;
                if (length == 1 && (key.get(0).length() < minSingleLen || TextNorm.STOPWORDS.contains(key.get(0)))) continue;
                // Skills from O*NET have no reuse level (null). Set.of(...).contains(null) throws, so a null is "not excluded", never passed to contains().
                String reuse = skills.get(skillId).reuseLevel();
                if (reuse != null && excludeReuse != null && excludeReuse.contains(reuse)) continue;
                Object[] entry = found.computeIfAbsent(skillId, k -> new Object[] {"", 0});
                if ((Integer) entry[1] == 0) entry[0] = String.join(" ", raw.subList(i, i + length));
                entry[1] = (Integer) entry[1] + 1;
                i += length;
                matched = true;
                break;
            }
            if (!matched) i++;
        }
        List<Mention> out = new ArrayList<>();
        for (Map.Entry<Long, Object[]> e : found.entrySet()) out.add(new Mention(e.getKey(), (String) e.getValue()[0], (Integer) e.getValue()[1]));
        return out;
    }

    public List<Mention> extract(String text, Set<String> excludeReuse) { return extract(text, excludeReuse, 3); }

    // ------------------------------------------------------------------------------------------------ extract from a person's document
    /**
     * Categories whose skills are not evidence of anything when they appear in a document. O*NET's "descriptor" elements (Monitoring, Writing,
     * Science, Negotiation, "Economics and Accounting" ...) are rated for nearly every occupation: they are broad on purpose, so finding the word
     * "monitoring" in a CV says nothing about the person. They stay searchable and can be added by hand.
     */
    static final String GENERIC_CATEGORY_PREFIX = "O*NET ";
    private static final Pattern NOISE = Pattern.compile(
        "(?i)(?:https?://|www\\.)\\S+|[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+|\\b[\\w-]+(?:\\.[\\w-]+)*\\.(?:com|org|io|edu|dev|co)(?:/\\S*)?");

    private static final Pattern BOUNDARY = Pattern.compile("[\\r\\n,;:|\u2022\u00b7\u25cf\u25aa\u25e6()\\[\\]{}]+|[.!?](?=\\s)|\\s[-\u2013\u2014]\\s");
    private static final Pattern NAMED = Pattern.compile(
        "(?<![\\p{L}\\p{N}])(\\p{Lu}[\\p{L}\\p{N}]*\\p{Lu}[\\p{L}\\p{N}]*|\\p{L}+\\d[\\p{L}\\p{N}]*|(?<=[\\p{Ll}\\p{N},;:] )\\p{Lu}\\p{Ll}+)(?![\\p{L}\\p{N}])");
    private volatile Set<String> ordinaryStems = Set.of();

    /** Word stems that are ordinary writing ("reduce", "science", "office"), measured on real CVs; a single such word alone is not taken as a skill. */
    public void setOrdinaryStems(Set<String> stems) { this.ordinaryStems = stems == null ? Set.of() : Set.copyOf(stems); }

    public int ordinaryStemCount() { return ordinaryStems.size(); }

    private boolean usableInDocument(SkillInfo info) {
        if (info == null) return false;
        if ("transversal".equals(info.reuseLevel())) return false;
        return info.category() == null || !info.category().startsWith(GENERIC_CATEGORY_PREFIX);
    }

    /**
     * Skills a document actually shows evidence of. Stricter than {@link #extract}, because a wrong skill on a profile costs more than a missing one:
     * <ul>
     *   <li>links, e-mail addresses and domain names are removed first ("linkedin.com/in/..." is not LinkedIn the skill);</li>
     *   <li>broad O*NET descriptors and ESCO transversal skills are ignored (see {@link #GENERIC_CATEGORY_PREFIX});</li>
     *   <li>a single word must be spelled like a catalogue name or alias (plurals allowed): "reduced" is not the software REDUCE, although both
     *       share the stem "reduc". Several-word names are still matched by stem, so "managing projects" finds "manage projects";</li>
     *   <li>a single word that is ordinary writing (see {@link #setOrdinaryStems}) is not taken as a skill.</li>
     * </ul>
     */
    public List<Mention> extractFromDocument(String text) {
        String cleaned = NOISE.matcher(text == null ? "" : text).replaceAll(" ");
        Set<String> writtenAsName = namedForms(cleaned);
        List<Candidate> candidates = new ArrayList<>();
        Map<Long, Integer> totals = new HashMap<>();
        Set<Integer> cueLines = new HashSet<>();
        int lineNo = -1;
        for (String line : cleaned.split("\\R")) {
            lineNo++;
            if (SKILLS_CUE.matcher(line).find()) cueLines.add(lineNo);
            int firstOfLine = candidates.size();
            // A name never runs across a comma, bullet, bracket or sentence end: "JavaScript, Frameworks: Spring" is not "JavaScript Framework".
            Matcher sep = BOUNDARY.matcher(line);
            int from = 0;
            boolean startsSentence = true;
            String before = null;                                   // the separator before this segment (null at the start of the line)
            while (true) {
                boolean more = sep.find();
                String segment = line.substring(from, more ? sep.start() : line.length());
                String after = more ? sep.group() : null;
                // A list item sits next to a comma, bullet or semicolon. Short sentences ("A swift reply. Spark of joy.") are not a list, however many there are on a line.
                boolean listy = (before != null && !endsSentence(before)) || (after != null && !endsSentence(after));
                if (!segment.isBlank()) scan(segment, candidates, startsSentence, lineNo, listy);
                if (!more) break;
                startsSentence = endsSentence(after);
                before = after;
                from = sep.end();
            }
            dropEverydayWithoutEvidence(candidates, firstOfLine, cueLines.contains(lineNo));
            Set<Long> onLine = new HashSet<>();
            for (int k = firstOfLine; k < candidates.size(); k++) onLine.add(candidates.get(k).skillId);
            for (int k = firstOfLine; k < candidates.size(); k++) candidates.get(k).listed = onLine.size() >= 3 && candidates.get(k).listItem;
            for (int k = firstOfLine; k < candidates.size(); k++) totals.merge(candidates.get(k).skillId, 1, Integer::sum);
        }
        Map<Long, Object[]> found = new LinkedHashMap<>();
        for (Candidate c : candidates) {
            // One bare word is the weakest evidence there is (set forth, reduced, office). It counts when the document writes it like a name, or says it
            // more than once, or lists it as its own item in a line of several skills ("Languages: Java, Python, SQL"); a several-word name is specific enough on its own.
            if (c.single && !(writtenAsName.contains(c.word) || totals.get(c.skillId) >= 2 || c.listed)) continue;
            Object[] entry = found.computeIfAbsent(c.skillId, k -> new Object[] {"", 0});
            if ((Integer) entry[1] == 0) entry[0] = c.text;
            entry[1] = (Integer) entry[1] + 1;
        }
        List<Mention> out = new ArrayList<>();
        for (Map.Entry<Long, Object[]> e : found.entrySet()) out.add(new Mention(e.getKey(), (String) e.getValue()[0], (Integer) e.getValue()[1]));
        out.sort(Comparator.comparingInt((Mention m) -> -m.count()).thenComparingLong(Mention::skillId));
        return out;
    }

    private static final class Candidate {
        final long skillId; final String text; final String word; final boolean single; boolean listItem; boolean listed;
        int tier; int line; boolean capital; boolean sentenceStart; boolean builtWith;
        Candidate(long skillId, String text, String word, boolean single) { this.skillId = skillId; this.text = text; this.word = word; this.single = single; }
    }

    /** Words the document writes the way a name is written: CamelCase / UPPER / with digits anywhere, or capitalised in the middle of a sentence or list. */
    private static Set<String> namedForms(String text) {
        Set<String> out = new HashSet<>();
        Matcher m = NAMED.matcher(text);
        while (m.find()) out.add(TextNorm.fold(m.group(1)));
        return out;
    }

    private static final Pattern SKILLS_CUE = Pattern.compile(
        "(?i)\\b(skills?|technolog(?:y|ies)|tech stack|stack|tools?|languages?|frameworks?|libraries|proficien\\w*|expertise|competenc\\w*|familiar with)\\b");
    private static final Pattern BUILT_WITH = Pattern.compile(
        "(?i)\\b(written|built|developed|coded|implemented|programmed|deployed|powered)\\s+(?:\\w+\\s+)?(in|with|using|on)\\b|\\bprogramming\\b");

    private static boolean endsSentence(String separator) { return separator.indexOf('.') >= 0 || separator.indexOf('!') >= 0 || separator.indexOf('?') >= 0; }

    private void scan(String segment, List<Candidate> sink, boolean startsSentence, int lineNo, boolean listy) {
        List<String> raw = TextNorm.tokens(segment);
        List<Boolean> caps = TextNorm.capitals(segment);
        if (caps.size() != raw.size()) caps = java.util.Collections.nCopies(raw.size(), Boolean.FALSE);       // never mis-align: no capital means less evidence
        boolean shortItem = raw.size() <= 3;
        List<String> stems = new ArrayList<>(raw.size());
        for (String t : raw) stems.add(TextNorm.stem(t));
        int i = 0, n = stems.size();
        while (i < n) {
            boolean matched = false;
            for (int length = Math.min(MAX_PHRASE_TOKENS, n - i); length >= 1; length--) {
                List<String> key = stems.subList(i, i + length);
                Long skillId = phraseMap.get(key);
                if (skillId == null) continue;
                int tier = 0;
                if (length == 1) {
                    String word = raw.get(i);
                    if (TextNorm.STOPWORDS.contains(word)) continue;
                    tier = Ambiguity.tier(word);
                    if (word.length() < 3) {
                        // C, R, Go: only as the skill's own name, and only with the evidence the gate asks for later
                        Long own = spelledLike(word);
                        if (own == null || !word.equals(labelKey.get(own))) continue;
                        skillId = own;
                    } else {
                        if (ordinaryStems.contains(key.get(0))) continue;
                        skillId = spelledLike(word);
                        if (skillId == null) continue;
                    }
                    // a lone everyday word is never enough to name a multi-word skill ("tools" is not "use IT tools")
                    if (tier > 0 && labelWords(skillId) > 1 && !TextNorm.compactKey(skills.get(skillId).label()).equals(word)) continue;
                } else if (!usableInDocument(skills.get(skillId)) || !writtenLikeAName(raw.subList(i, i + length))) {
                    continue;
                }
                Candidate c = new Candidate(skillId, String.join(" ", raw.subList(i, i + length)), length == 1 ? raw.get(i) : null, length == 1);
                c.listItem = shortItem && listy;
                c.tier = tier;
                c.line = lineNo;
                c.capital = caps.get(i);
                c.sentenceStart = startsSentence && i == 0;
                c.builtWith = BUILT_WITH.matcher(String.join(" ", raw.subList(Math.max(0, i - 3), i + 1))).find();
                sink.add(c);
                i += length;
                matched = true;
                break;
            }
            if (!matched) i++;
        }
    }

    /**
     * An everyday-English name (Go, Design, Security, R) needs more than its spelling: a capital letter AND a skills context (a "Skills" or "Languages"
     * heading, "written in", "built with", or a line holding at least two other distinctive skills). The tier comes from the frequency table (see
     * {@link Ambiguity}). A merely familiar word (Rust, Spark, Swift; tier 1) is already held back by the rule in {@link #extractFromDocument}: one
     * bare word must be written like a name (a capital inside a sentence), repeated, or an item in a list, so "Rust on the car" gives nothing.
     * Dropped candidates are removed before the line is counted, so an everyday word never helps another word count as "listed".
     */
    private static void dropEverydayWithoutEvidence(List<Candidate> candidates, int firstOfLine, boolean cueLine) {
        Set<Long> distinctive = new HashSet<>();
        for (int k = firstOfLine; k < candidates.size(); k++) if (candidates.get(k).tier == 0) distinctive.add(candidates.get(k).skillId);
        for (int k = candidates.size() - 1; k >= firstOfLine; k--) {
            Candidate c = candidates.get(k);
            if (c.tier < 2) continue;
            int others = distinctive.size() - (distinctive.contains(c.skillId) ? 1 : 0);
            if (!(c.capital && (others >= 2 || cueLine || c.builtWith))) candidates.remove(k);
        }
    }

    private int labelWords(long skillId) { return TextNorm.tokens(TextNorm.stripParenthetical(skills.get(skillId).label())).size(); }

    /**
     * A several-word match must read like a catalogue name or alias (a plural is fine), not merely share word stems with one: "traffic signed off"
     * is not the skill "traffic signs". Stem matching only finds the candidate; the written words still have to agree with a name.
     */
    private boolean writtenLikeAName(List<String> words) {
        if (keyMap.containsKey(TextNorm.compactKey(String.join(" ", words)))) return true;
        List<String> singular = new ArrayList<>(words.size());
        for (String w : words) singular.add(w.length() > 3 && w.endsWith("s") && !w.endsWith("ss") ? w.substring(0, w.length() - 1) : w);
        String key = TextNorm.compactKey(String.join(" ", singular));
        if (keyMap.containsKey(key)) return true;
        String last = words.get(words.size() - 1);
        return keyMap.containsKey(TextNorm.compactKey(String.join(" ", words.subList(0, words.size() - 1))) + last + "s");
    }

    /** The usable skill whose name or alias is exactly this word (or its singular); one named exactly so beats one that only lists it as an alias, then the most widely used. */
    private Long spelledLike(String word) {
        String key = TextNorm.compactKey(word);
        List<Long> owners = keyMap.get(key);
        if ((owners == null || owners.isEmpty()) && key.length() > 3 && key.endsWith("s")) owners = keyMap.get(key.substring(0, key.length() - 1));
        if (owners == null) return null;
        Long best = null;
        for (Long id : owners) {
            if (!usableInDocument(skills.get(id))) continue;
            boolean exactLabel = key.equals(labelKey.get(id)), bestExact = best != null && key.equals(labelKey.get(best));
            if (best == null || (exactLabel && !bestExact) || (exactLabel == bestExact && skills.get(id).popularity() > skills.get(best).popularity())) best = id;
        }
        return best;
    }
}
