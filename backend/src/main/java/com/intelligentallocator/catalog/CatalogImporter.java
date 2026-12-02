package com.intelligentallocator.catalog;

import com.intelligentallocator.domain.SkillKind;
import com.intelligentallocator.util.TextNorm;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Builds the skills catalogue from the original publisher archives (read in place from the zip files, never unpacked or edited):
 * <ul>
 *   <li>ESCO v1.2.1 (European Commission): skills_en, digitalSkillsCollection_en, broaderRelationsSkillPillar_en, occupationSkillRelations_en, skillSkillRelations_en</li>
 *   <li>O*NET 30.3 (U.S. Department of Labor): software_skills (technologies), knowledge, essential_skills, transferable_skills</li>
 * </ul>
 * Derived, never typed in: skills and aliases (an ESCO skill and an O*NET technology with the same normalised name become ONE skill),
 * relatedness (cosine similarity between the sets of occupations that use two skills, computed separately for O*NET and ESCO, plus ESCO's
 * own curated links at a constant strength), and popularity (how many occupations use the skill).
 *
 * The write is one transaction: a failure leaves the previous catalogue (or an empty one) untouched, never half a catalogue.
 */
@Service
public class CatalogImporter {
    static final int NEIGHBOURS_PER_SKILL = 12;
    static final double MIN_COSINE = 0.30;
    static final int ONET_MIN_SUPPORT = 3;       // a technology must be used by at least this many occupations to get neighbours
    static final int ESCO_MIN_SUPPORT = 4;
    static final double ESCO_CURATED_STRENGTH = 0.5;   // ESCO's own links carry no weight; this constant is a documented choice
    static final int BATCH = 4000;
    /** Bump when the scope rules change: {@link #syncScope} then re-applies them to an existing catalogue in place. */
    public static final String SCOPE_VERSION = "2";
    static final String[] ESCO_ICT_CODES = {"S5", "061"};
    /** An IT technology used by at least this many occupations is in the computing scope even if O*NET flags it neither hot nor in demand. */
    static final int ONET_MIN_OCCUPATIONS = 10;

    /**
     * O*NET technology categories (Element ID prefixes) that are information technology. Everything else (office suites, accounting, medical, CAD,
     * GIS, e-mail, games ...) stays in the catalogue but outside the computing scope.
     */
    static final String[] IT_TECH_PREFIXES = {
        "2.E.6.a", "2.E.6.b", "2.E.6.d", "2.E.6.e", "2.E.6.f", "2.E.6.g", "2.E.6.h", "2.E.6.i", "2.E.6.j", "2.E.6.k", "2.E.6.l", "2.E.6.m",
        "2.E.7.",                       // configuration management, development environments, integration, GUI, testing, architecture, web platforms, compilers
        "2.E.10.a", "2.E.10.d", "2.E.11.", "2.E.12.", "2.E.13.", "2.E.14.", "2.E.15.c", "2.E.15.f", "2.E.16.i", "2.E.17.a"};

    /**
     * Topics removed from the GitHub Explore scope: games, entertainment, social apps, companies' consumer products, universities, hobby and science
     * topics, and meta words that are not skills. Written as a regular expression on the topic id and display name; it only ever removes.
     */
    static final java.util.regex.Pattern EXPLORE_EXCLUDE = java.util.regex.Pattern.compile(
        "game|shooter|shoot-em|simulator|roguelike|metroidvania|platformer|^4x$|tactic|strateg|battle|survival|dungeon|visual novel|interactive[ -](fiction|film)|"
      + "anime|machinima|demoscene|^3d$|minecraft|minetest|kerbal|elite dangerous|genshin|league of legends|valorant|undertale|touhou|roblox|vrchat|factorio|"
      + "godot|goldsrc|id tech|build engine|endless sky|bzflag|unigine|unreal|quakec|steam|twitch|youtube|tiktok|instagram|facebook|spotify|netflix|whatsapp|"
      + "wechat|telegram|discord|guilded|pixiv|myanimelist|reddit|twitter|\\bvk\\b|blue archive|teeworlds|garry|animal crossing|mount & blade|warcraft|guild wars|"
      + "yu-gi-oh|space station|space engineers|ludum|hackathon|hack club|first (robotics|tech)|^first$|universit|tennessee|wetterdienst|ukagaka|utau|pewpew|"
      + "playdate|pico-8|game ?boy|zx spectrum|motorola 68000|nintendo|flipper|roomba|remarkable|oculus|nexus mods|riot|vehicular|kart|music-game|rhythm|puzzle|"
      + "racing|sports|tennis|incremental|massively|real-time|turn-based|wargame|mud-game|arcade|casual|artillery|stealth|light-gun|life-simulator|god-game|"
      + "city-building|time-management|text-adventure|adventure|action|alternate reality|geocaching|scambaiting|queer|transgender|christianity|covid|climate|"
      + "citizen science|screenwriting|marketing|whistleblowing|portfolio|interview|bootcamp|coursera|leetcode|hackerrank|codechef|learning|^stem$|education|"
      + "^art|pixel art|animation|emoji|^font|anki|joplin|to-do|getting things done|you need a budget|astronom|astrophys|chemistry|molecul|physics|quantum field|"
      + "synthetic biology|biological|gene ontology|obo foundry|nasa|digital public good|^glam|open access|creative commons|general public license|cheat sheet|tldr|"
      + "tutorial|^demo|dotfiles|portugol|esolang|calculate pi|mazes|einstein|julia sets|cellular automaton|^automaton|finance|binance|bitcoin|monero|"
      + "cryptocurrency|ethereum|solana|the open network|^neo$|^sui$|move-sui|nostr|mastodon|misskey|fediverse|bluesky|indieweb|zeronet|dmx512|art-net|midi|"
      + "musicxml|pipewire|apple music|soundcloud|dark mode|photogrammetry|point cloud|medical imaging|eeg|epitech|itmo|^mada$|^hms$|^gcj|wiiconnect|ekşi|"
      + "duckduckgo|vysok|stack overflow|^vlc$|^tas$|^support$|^source$|^project$|^code$|^development$|^generator|^extension$|^image$|^video$|^app$|^client$|"
      + "^desktop$|^mobile$|^server$|^tool$|^website$|^template$|^data$|^dataset$|^framework$|^library$|^software$|^web$|^network$|^open source$|^community|"
      + "^privacy|^product|^publishing|^medium$|^blogger|^gmail|^google (admin|calendar|chat|classroom|docs|drive|forms|groups|keep|meet|sheets|slides|tasks|vault|"
      + "workspace|maps)$|^google$|^microsoft$|^apple$|^nvidia$|^mozilla$|^openai$|^claude$|^chatgpt$|^cursor$|^netfree|^evergreen|^entity resolution|"
      + "^error propagation|^sanitization|^handshake|^generative adversarial|^matter$|^pass$|^satellite|^mathematics|^statistics|^simulation|^robotics|"
      + "^graphic design|^project management|^documentation|^configuration|^instrumentation|^wiki$|^reconnaissance|^exploit$|^hacking",
        java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public CatalogImporter(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public record Result(long skills, long aliases, long relations, boolean imported) {}

    static final class Draft {
        String label;
        SkillKind kind;
        String category, description, escoUri, onetKey, reuseLevel;
        boolean hot;
        /** In the computing scope: offered, searched and found in documents. */
        boolean cs;
        /** Set by the quality gate when a task phrase was renamed to what it is about. */
        boolean renamed;
        int popularity;
        final Map<String, String> aliases = new LinkedHashMap<>();     // alias_key -> alias text

        Draft(String label, SkillKind kind) { this.label = label; this.kind = kind; }

        void addAlias(String text) {
            text = text == null ? "" : text.strip();
            if (text.isEmpty() || text.length() > 250) return;
            String key = TextNorm.compactKey(text);
            if (!key.isEmpty()) aliases.putIfAbsent(key, text);
        }
    }

    // ------------------------------------------------------------------------------------------------ CSV plumbing
    private static CSVParser parse(ZipFile zip, String suffix) throws IOException {
        ZipEntry entry = zip.stream().filter(e -> !e.isDirectory() && e.getName().endsWith(suffix)).findFirst()
            .orElseThrow(() -> new IOException(suffix + " not found in " + zip.getName()));
        InputStream in = zip.getInputStream(entry);
        PushbackReader reader = new PushbackReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1);
        int first = reader.read();                      // a UTF-8 byte-order mark would otherwise end up in the first column name
        if (first != -1 && first != 0xFEFF) reader.unread(first);
        return CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).build().parse(reader);
    }

    private static String get(CSVRecord r, String column) { return r.isMapped(column) && r.isSet(column) ? r.get(column) : ""; }

    private static List<String> splitLabels(String value) {
        List<String> out = new ArrayList<>();
        for (String part : (value == null ? "" : value.replace("\r", "")).split("\n")) if (!part.isBlank()) out.add(part.strip());
        return out;
    }

    private interface RowHandler { void accept(CSVRecord row); }

    private static void forEachRow(ZipFile zip, String suffix, RowHandler handler) throws IOException {
        try (CSVParser parser = parse(zip, suffix)) {
            for (CSVRecord record : parser) handler.accept(record);
        }
    }

    private static Path find(Path dir, String... globs) throws IOException {
        for (String glob : globs) {
            List<Path> hits = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, glob)) { stream.forEach(hits::add); }
            if (!hits.isEmpty()) { Collections.sort(hits); return hits.get(0); }
        }
        return null;
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[1 << 20];
            for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : digest.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    // ------------------------------------------------------------------------------------------------ O*NET
    private Map<Integer, Set<String>> readOnet(Path path, List<Draft> drafts, Map<String, Integer> keyIndex, Consumer<String> log) throws IOException {
        Map<Integer, Set<String>> techOccupations = new HashMap<>();
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Map<String, LinkedHashMap<String, Integer>> categories = new HashMap<>();
            Map<String, Boolean> hot = new HashMap<>();
            Map<String, Set<String>> occupations = new HashMap<>();
            Map<String, Boolean> itFlag = new HashMap<>();
            Map<String, Boolean> inDemand = new HashMap<>();
            Map<String, String> names = new LinkedHashMap<>();
            forEachRow(zip, "software_skills.csv", row -> {
                String example = get(row, "Workplace Example").strip();
                if (example.isEmpty()) return;
                String key = TextNorm.compactKey(example);
                names.putIfAbsent(key, example);
                categories.computeIfAbsent(key, k -> new LinkedHashMap<>()).merge(get(row, "Element Name").strip(), 1, Integer::sum);
                hot.merge(key, "Y".equals(get(row, "Hot Technology")), Boolean::logicalOr);
                String element = get(row, "Element ID");
                boolean it = false;
                for (String prefix : IT_TECH_PREFIXES) if (element.startsWith(prefix)) { it = true; break; }
                itFlag.merge(key, it, Boolean::logicalOr);
                inDemand.merge(key, "Y".equals(get(row, "In Demand")), Boolean::logicalOr);
                occupations.computeIfAbsent(key, k -> new HashSet<>()).add(get(row, "O*NET-SOC Code"));
            });
            // In the computing scope: an IT category AND either flagged Hot Technology / In Demand by O*NET itself, or used by many occupations.
            // (The IT categories also hold thousands of vertical products - reservation, salon, court-records software - that are not skills.)
            for (String key : names.keySet()) {
                itFlag.put(key, itFlag.getOrDefault(key, false) && (hot.getOrDefault(key, false) || inDemand.getOrDefault(key, false) || occupations.get(key).size() >= ONET_MIN_OCCUPATIONS));
            }
            for (Map.Entry<String, String> e : names.entrySet()) {
                String key = e.getKey(), name = e.getValue();
                String category = categories.get(key).entrySet().stream().max(Comparator.comparingInt(Map.Entry::getValue)).get().getKey();
                Integer index = keyIndex.get(key);
                if (index == null) {
                    Draft d = new Draft(name, SkillKind.TECHNOLOGY);
                    d.category = category;
                    d.onetKey = name;
                    d.hot = hot.getOrDefault(key, false);
                    d.cs = itFlag.getOrDefault(key, false);
                    d.popularity = occupations.get(key).size();
                    drafts.add(d);
                    index = drafts.size() - 1;
                    keyIndex.put(key, index);
                } else {
                    Draft d = drafts.get(index);
                    d.onetKey = name;
                    d.hot = hot.getOrDefault(key, false);
                    d.cs = d.cs || itFlag.getOrDefault(key, false);
                    if (d.category == null) d.category = category;
                    if (d.kind != SkillKind.SKILL) d.kind = SkillKind.TECHNOLOGY;
                    d.popularity = Math.max(d.popularity, occupations.get(key).size());
                }
                drafts.get(index).addAlias(name);
                techOccupations.computeIfAbsent(index, k -> new HashSet<>()).addAll(occupations.get(key));
            }
            Set<String> allOccupations = new HashSet<>();
            occupations.values().forEach(allOccupations::addAll);
            log.accept("  O*NET: " + names.size() + " technology examples across " + allOccupations.size() + " occupations");

            String[][] elementFiles = {{"knowledge.csv", "KNOWLEDGE"}, {"essential_skills.csv", "SKILL"}, {"transferable_skills.csv", "SKILL"}};
            for (String[] file : elementFiles) {
                SkillKind kind = SkillKind.valueOf(file[1]);
                Map<String, Set<String>> important = new HashMap<>();
                Map<String, String> labels = new LinkedHashMap<>();
                forEachRow(zip, file[0], row -> {
                    if (!"IM".equals(get(row, "Scale ID"))) return;
                    String name = get(row, "Element Name").strip();
                    labels.put(name, get(row, "Element ID"));
                    String value = get(row, "Data Value");
                    if (!"Y".equals(get(row, "Recommend Suppress")) && (value.isBlank() ? 0.0 : Double.parseDouble(value)) >= 3.0) {
                        important.computeIfAbsent(name, k -> new HashSet<>()).add(get(row, "O*NET-SOC Code"));
                    }
                });
                for (String name : labels.keySet()) {
                    String key = TextNorm.compactKey(name);
                    Integer index = keyIndex.get(key);
                    if (index == null) {
                        Draft d = new Draft(name, kind);
                        d.category = "O*NET " + (kind == SkillKind.KNOWLEDGE ? "knowledge" : "skill");
                        d.onetKey = name;
                        d.popularity = important.getOrDefault(name, Set.of()).size();
                        drafts.add(d);
                        index = drafts.size() - 1;
                        keyIndex.put(key, index);
                    } else if (drafts.get(index).onetKey == null) {
                        drafts.get(index).onetKey = name;
                    }
                    drafts.get(index).addAlias(name);
                }
                log.accept("  O*NET " + file[0] + ": " + labels.size() + " elements");
            }
        }
        return techOccupations;
    }

    // ------------------------------------------------------------------------------------------------ ESCO
    private Map<String, Integer> readEsco(Path path, List<Draft> drafts, Map<String, Integer> keyIndex, Consumer<String> log) throws IOException {
        Map<String, Integer> uriToIndex = new HashMap<>();
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Map<String, String> digital = new HashMap<>();
            forEachRow(zip, "digitalSkillsCollection_en.csv", row -> digital.put(get(row, "conceptUri"), get(row, "broaderConceptPT").split("\\|")[0].strip()));
            Map<String, String> broader = new HashMap<>();
            Map<String, Set<String>> parents = new HashMap<>();
            forEachRow(zip, "broaderRelationsSkillPillar_en.csv", row -> {
                parents.computeIfAbsent(get(row, "conceptUri"), k -> new HashSet<>()).add(get(row, "broaderUri"));
                if ("KnowledgeSkillCompetence".equals(get(row, "conceptType"))) broader.putIfAbsent(get(row, "conceptUri"), get(row, "broaderLabel"));
            });
            Map<String, String> groupCode = new HashMap<>();
            forEachRow(zip, "skillGroups_en.csv", row -> groupCode.put(get(row, "conceptUri"), get(row, "code")));
            Map<String, Boolean> ictCache = new HashMap<>();
            // The file lists some concepts twice (two releases of one URI): keep the most recently modified row.
            Map<String, CSVRecord> latest = new LinkedHashMap<>();
            try (CSVParser parser = parse(zip, "skills_en.csv")) {
                for (CSVRecord row : parser) {
                    String status = row.isMapped("status") && row.isSet("status") ? row.get("status") : "released";
                    if (!"released".equals(status)) continue;
                    String uri = get(row, "conceptUri");
                    CSVRecord current = latest.get(uri);
                    if (current == null || get(row, "modifiedDate").compareTo(get(current, "modifiedDate")) > 0) latest.put(uri, row);
                }
                int count = 0;
                for (CSVRecord row : latest.values()) {
                    String label = get(row, "preferredLabel").strip();
                    if (label.isEmpty()) continue;
                    String uri = get(row, "conceptUri");
                    SkillKind kind = "knowledge".equals(get(row, "skillType")) ? SkillKind.KNOWLEDGE : SkillKind.SKILL;
                    String category = digital.get(uri) != null && !digital.get(uri).isEmpty() ? digital.get(uri) : broader.get(uri);
                    String description = get(row, "description").strip();
                    if (description.isEmpty()) description = get(row, "definition").strip();
                    if (description.isEmpty()) description = null;
                    String reuse = get(row, "reuseLevel").isEmpty() ? null : get(row, "reuseLevel");
                    String base = TextNorm.stripParenthetical(label);
                    String key = TextNorm.compactKey(base);
                    boolean inScope = digital.containsKey(uri) && isIct(uri, groupCode, parents, ictCache);
                    Integer existing = keyIndex.get(key);
                    int index;
                    if (existing != null && drafts.get(existing).escoUri == null) {
                        Draft d = drafts.get(existing);
                        d.escoUri = uri;
                        if (d.description == null) d.description = description;
                        d.reuseLevel = reuse;
                        if (d.category == null) d.category = category;
                        index = existing;
                    } else {
                        Draft d = new Draft(!base.equals(label) && kind == SkillKind.KNOWLEDGE ? base : label, kind);
                        d.category = category;
                        d.description = description;
                        d.escoUri = uri;
                        d.reuseLevel = reuse;
                        drafts.add(d);
                        index = drafts.size() - 1;
                        keyIndex.putIfAbsent(key, index);
                    }
                    uriToIndex.put(uri, index);
                    Draft d = drafts.get(index);
                    d.cs = d.cs || inScope;
                    d.addAlias(label);
                    d.addAlias(base);
                    List<String> alts = new ArrayList<>(splitLabels(get(row, "altLabels")));
                    alts.addAll(splitLabels(get(row, "hiddenLabels")));
                    for (String alt : alts) { d.addAlias(alt); d.addAlias(TextNorm.stripParenthetical(alt)); }
                    count++;
                }
                log.accept("  ESCO: " + count + " skills read (" + digital.size() + " are in the digital-skills collection)");
            }
        }
        return uriToIndex;
    }

    /** Under ESCO's "working with computers" (S5) or the ISCED-F information and communication technologies field (061). */
    private static boolean isIct(String uri, Map<String, String> groupCode, Map<String, Set<String>> parents, Map<String, Boolean> cache) {
        Boolean known = cache.get(uri);
        if (known != null) return known;
        cache.put(uri, false);                                            // guards against cycles
        boolean result = false;
        String code = groupCode.getOrDefault(uri, "");
        for (String prefix : ESCO_ICT_CODES) if (code.startsWith(prefix)) { result = true; break; }
        if (!result) for (String parent : parents.getOrDefault(uri, Set.of())) if (isIct(parent, groupCode, parents, cache)) { result = true; break; }
        cache.put(uri, result);
        return result;
    }

    // ------------------------------------------------------------------------------------------------ GitHub Explore
    private static Map<String, String> frontMatter(String text) {
        Map<String, String> fields = new LinkedHashMap<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^---\\r?\\n(.*?)\\r?\\n---", java.util.regex.Pattern.DOTALL).matcher(text);
        if (!m.find()) return fields;
        for (String line : m.group(1).split("\\r?\\n")) {
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String key = line.substring(0, colon).strip();
            String value = line.substring(colon + 1).strip();
            if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"") || value.startsWith("'") && value.endsWith("'"))) value = value.substring(1, value.length() - 1);
            if (!key.isEmpty()) fields.put(key, value);
        }
        return fields;
    }

    /**
     * GitHub Explore topics (community-curated pages for languages, frameworks, tools and standards; CC BY 4.0) into computing-scope skills. Fills what
     * ESCO and O*NET lack (JWT, REST API, Tailwind CSS ...). Only topics with a Wikipedia article count: that is the verification that the name is a
     * real, established thing. Merges into an existing skill with the same name, otherwise adds one.
     */
    private int readExplore(Path path, List<Draft> drafts, Map<String, Integer> keyIndex, Consumer<String> log) throws IOException {
        int count = 0;
        try (ZipFile zip = new ZipFile(path.toFile())) {
            List<? extends ZipEntry> entries = zip.stream().filter(e -> !e.isDirectory()).sorted(Comparator.comparing(ZipEntry::getName)).toList();
            for (ZipEntry entry : entries) {
                String name = entry.getName();
                int topicsAt = name.indexOf("topics/");
                if (topicsAt < 0 || !name.endsWith("/index.md")) continue;
                String[] pathParts = name.substring(topicsAt).split("/");
                if (pathParts.length != 3) continue;
                String topic = pathParts[1];
                Map<String, String> fields;
                try (InputStream in = zip.getInputStream(entry)) { fields = frontMatter(new String(in.readAllBytes(), StandardCharsets.UTF_8)); }
                String label = fields.getOrDefault("display_name", "").strip();
                if (label.isEmpty() || fields.getOrDefault("wikipedia_url", "").isEmpty()) continue;
                if (EXPLORE_EXCLUDE.matcher(label).find() || EXPLORE_EXCLUDE.matcher(topic).find()) continue;
                String base = TextNorm.stripParenthetical(label);
                String key = TextNorm.compactKey(base);
                if (key.isEmpty()) continue;
                Integer index = keyIndex.get(key);
                String shortDescription = fields.getOrDefault("short_description", "");
                if (index == null) {
                    boolean technology = !fields.getOrDefault("github_url", "").isEmpty() || !fields.getOrDefault("released", "").isEmpty() || !fields.getOrDefault("created_by", "").isEmpty();
                    Draft d = new Draft(base, technology ? SkillKind.TECHNOLOGY : SkillKind.KNOWLEDGE);
                    d.category = "GitHub topic";
                    d.description = shortDescription.isEmpty() ? null : shortDescription;
                    drafts.add(d);
                    index = drafts.size() - 1;
                    keyIndex.put(key, index);
                }
                Draft d = drafts.get(index);
                d.cs = true;
                if (d.description == null && !shortDescription.isEmpty()) d.description = shortDescription;
                d.addAlias(label);
                d.addAlias(base);
                d.addAlias(topic.replace("-", " "));
                for (String alias : fields.getOrDefault("aliases", "").split(",")) d.addAlias(alias.strip().replace("-", " "));
                count++;
            }
        }
        log.accept("  GitHub Explore: " + count + " topics in the computing scope");
        return count;
    }

    // ------------------------------------------------------------------------------------------------ relatedness
    record Edge(int a, int b, double cosine) {}

    /**
     * Cosine similarity between binary occupation sets, top {@link #NEIGHBOURS_PER_SKILL} per skill. For binary vectors the dot product is
     * the number of shared occupations, so it is computed through an inverted index (occupation to skills) instead of a dense matrix.
     */
    static List<Edge> topNeighbours(Map<Integer, Set<String>> pairs, int minSupport) {
        List<Integer> rowIds = new ArrayList<>();
        List<int[]> rowOccs = new ArrayList<>();
        Map<String, Integer> occIndex = new HashMap<>();
        for (Map.Entry<Integer, Set<String>> e : pairs.entrySet()) {
            if (e.getValue().size() < minSupport) continue;
            int[] occs = new int[e.getValue().size()];
            int k = 0;
            for (String o : e.getValue()) occs[k++] = occIndex.computeIfAbsent(o, x -> occIndex.size());
            rowIds.add(e.getKey());
            rowOccs.add(occs);
        }
        int rows = rowIds.size();
        if (rows == 0) return List.of();
        List<List<Integer>> postings = new ArrayList<>();
        for (int i = 0; i < occIndex.size(); i++) postings.add(new ArrayList<>());
        for (int r = 0; r < rows; r++) for (int occ : rowOccs.get(r)) postings.get(occ).add(r);
        int[] shared = new int[rows];
        List<Edge> edges = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            List<Integer> touched = new ArrayList<>();
            for (int occ : rowOccs.get(r)) {
                for (int other : postings.get(occ)) {
                    if (other == r) continue;
                    if (shared[other]++ == 0) touched.add(other);
                }
            }
            List<Edge> candidates = new ArrayList<>();
            double sizeA = rowOccs.get(r).length;
            for (int other : touched) {
                double cosine = shared[other] / Math.sqrt(sizeA * rowOccs.get(other).length);
                shared[other] = 0;
                if (cosine >= MIN_COSINE) candidates.add(new Edge(rowIds.get(r), rowIds.get(other), cosine));
            }
            candidates.sort(Comparator.comparingDouble(Edge::cosine).reversed().thenComparingInt(Edge::b));
            edges.addAll(candidates.subList(0, Math.min(NEIGHBOURS_PER_SKILL, candidates.size())));
        }
        return edges;
    }

    private record Rel(double strength, String source) {}

    // ------------------------------------------------------------------------------------------------ import
    public boolean isEmpty() {
        Long n = jdbc.queryForObject("select count(*) from skills", Long.class);
        return n == null || n == 0;
    }

    public Result importCatalog(Path rawDir, boolean force, Consumer<String> log) throws Exception {
        Path escoZip = find(rawDir, "esco*.zip", "ESCO*.zip");
        Path onetZip = find(rawDir, "onet*.zip", "db_*_csv.zip");
        if (escoZip == null || onetZip == null) {
            throw new IOException("Reference datasets not found in " + rawDir.toAbsolutePath().normalize() + ". Expected the ESCO classification CSV zip (esco*.zip) and the O*NET database CSV zip (onet*.zip).");
        }
        Long existing = jdbc.queryForObject("select count(*) from skills", Long.class);
        if (existing != null && existing > 0 && !force) {
            log.accept("Catalogue already contains " + existing + " skills - nothing to do.");
            return new Result(existing, 0, 0, false);
        }
        log.accept("Reading " + escoZip.getFileName() + " and " + onetZip.getFileName() + " ...");
        List<Draft> drafts = new ArrayList<>();
        Map<String, Integer> keyIndex = new HashMap<>();
        Map<Integer, Set<String>> techOccupations = readOnet(onetZip, drafts, keyIndex, log);      // O*NET first so ESCO entries with the same name merge into the technology
        Map<String, Integer> uriToIndex = readEsco(escoZip, drafts, keyIndex, log);
        Path exploreZip = find(rawDir, "github-explore*.zip", "explore*.zip");
        int exploreCount = exploreZip == null ? 0 : readExplore(exploreZip, drafts, keyIndex, log);
        if (exploreZip == null) log.accept("  (no github-explore*.zip in data/raw: the computing scope uses ESCO and O*NET only)");

        Map<Integer, Set<String>> escoOccupations = new HashMap<>();
        List<Edge> curated = new ArrayList<>();
        try (ZipFile zip = new ZipFile(escoZip.toFile())) {
            forEachRow(zip, "occupationSkillRelations_en.csv", row -> {
                Integer index = uriToIndex.get(get(row, "skillUri"));
                if (index != null) escoOccupations.computeIfAbsent(index, k -> new HashSet<>()).add(get(row, "occupationUri"));
            });
            forEachRow(zip, "skillSkillRelations_en.csv", row -> {
                Integer a = uriToIndex.get(get(row, "originalSkillUri")), b = uriToIndex.get(get(row, "relatedSkillUri"));
                if (a != null && b != null && !a.equals(b)) curated.add(new Edge(a, b, ESCO_CURATED_STRENGTH));
            });
        }
        escoOccupations.forEach((index, occs) -> drafts.get(index).popularity = Math.max(drafts.get(index).popularity, occs.size()));
        log.accept("  ESCO: " + escoOccupations.values().stream().mapToInt(Set::size).sum() + " occupation-skill relations, " + curated.size() + " skill-skill relations");

        CatalogQuality.Outcome quality = CatalogQuality.apply(drafts);          // last step before anything is stored: see CatalogQuality
        Map<Draft, Integer> slot = new java.util.IdentityHashMap<>();
        for (int i = 0; i < drafts.size(); i++) slot.put(drafts.get(i), i);
        Map<Integer, Integer> moved = new HashMap<>();
        for (Draft[] pair : quality.merges()) moved.put(slot.get(pair[1]), slot.get(pair[0]));
        moved.forEach((lost, keep) -> {                                         // a removed spelling's occupation links and ESCO relations move to the kept skill
            if (techOccupations.containsKey(lost)) techOccupations.computeIfAbsent(keep, k -> new HashSet<>()).addAll(techOccupations.get(lost));
            if (escoOccupations.containsKey(lost)) escoOccupations.computeIfAbsent(keep, k -> new HashSet<>()).addAll(escoOccupations.get(lost));
        });
        List<Edge> relinked = new ArrayList<>();
        for (Edge e : curated) {
            int a = moved.getOrDefault(e.a(), e.a()), b = moved.getOrDefault(e.b(), e.b());
            if (a != b) relinked.add(new Edge(a, b, e.cosine()));
        }
        curated.clear();
        curated.addAll(relinked);
        long inScope = drafts.stream().filter(d -> d.cs).count();
        log.accept("  Quality gate: " + quality.stats());

        log.accept("Deriving skill relatedness from occupation data ...");
        Map<Long, Rel> best = new HashMap<>();
        for (Edge e : topNeighbours(techOccupations, ONET_MIN_SUPPORT)) offer(best, e.a(), e.b(), e.cosine(), "onet_occupations");
        for (Edge e : topNeighbours(escoOccupations, ESCO_MIN_SUPPORT)) offer(best, e.a(), e.b(), e.cosine(), "esco_occupations");
        for (Edge e : curated) if (!best.containsKey(pair(e.a() + 1, e.b() + 1))) offer(best, e.a(), e.b(), e.cosine(), "esco_relation");
        String escoSha = sha256(escoZip), onetSha = sha256(onetZip);
        String exploreSha = exploreZip == null ? null : sha256(exploreZip);

        log.accept("Writing " + drafts.size() + " skills ...");
        long[] counts = new long[2];
        tx.executeWithoutResult(status -> {
            if (existing != null && existing > 0) {
                log.accept("Removing the existing catalogue (force) ...");
                jdbc.update("delete from skill_relations");
                jdbc.update("delete from skill_aliases");
                jdbc.update("delete from skills");
                jdbc.update("delete from catalog_meta");
            }
            List<Object[]> skillRows = new ArrayList<>(), aliasRows = new ArrayList<>();
            int id = 0;
            for (Draft d : drafts) {
                id++;
                skillRows.add(new Object[] {id, cut(d.label, 255), cut(TextNorm.compactKey(TextNorm.stripParenthetical(d.label)), 255), d.kind.name(),
                    d.category == null || d.category.isEmpty() ? null : cut(d.category, 255), d.description, d.escoUri,
                    d.onetKey == null ? null : cut(d.onetKey, 255), d.reuseLevel, d.hot, d.popularity, d.cs});
                d.addAlias(d.label);
                for (Map.Entry<String, String> a : d.aliases.entrySet()) aliasRows.add(new Object[] {id, cut(a.getValue(), 255), cut(a.getKey(), 255)});
            }
            batch("insert into skills (id,label,label_key,kind,category,description,esco_uri,onet_key,reuse_level,is_hot,popularity,is_cs) values (?,?,?,?,?,?,?,?,?,?,?,?)", skillRows);
            batch("insert into skill_aliases (skill_id,alias,alias_key) values (?,?,?)", aliasRows);
            List<Object[]> relationRows = new ArrayList<>(best.size());
            for (Map.Entry<Long, Rel> e : best.entrySet()) {
                relationRows.add(new Object[] {e.getKey() >> 32, e.getKey() & 0xFFFFFFFFL, Math.round(e.getValue().strength() * 10000.0) / 10000.0, e.getValue().source()});
            }
            batch("insert into skill_relations (skill_id,related_id,strength,source) values (?,?,?,?)", relationRows);
            Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
            String metaSql = "insert into catalog_meta (dataset,version,source_file,sha256,license,record_count,imported_at) values (?,?,?,?,?,?,?)";
            jdbc.update(metaSql, "ESCO", "v1.2.1", escoZip.getFileName().toString(), escoSha, "CC BY 4.0 (European Commission)", uriToIndex.size(), now);
            jdbc.update(metaSql, "O*NET", "30.3", onetZip.getFileName().toString(), onetSha, "CC BY 4.0 (U.S. Department of Labor)", techOccupations.size(), now);
            writeScopeMeta(exploreZip, exploreSha, exploreCount, (int) inScope, now);
            counts[0] = aliasRows.size();
            counts[1] = relationRows.size();
        });
        log.accept("  " + counts[0] + " aliases, " + counts[1] + " relations");
        log.accept("Catalogue import complete (" + inScope + " skills in the computing scope).");
        return new Result(drafts.size(), counts[0], counts[1], true);
    }


    // ------------------------------------------------------------------------------------------------ scope metadata and in-place upgrade
    private void writeScopeMeta(Path exploreZip, String exploreSha, int exploreCount, int csTotal, Timestamp now) {
        String metaSql = "insert into catalog_meta (dataset,version,source_file,sha256,license,record_count,imported_at) values (?,?,?,?,?,?,?)";
        jdbc.update(metaSql, "CS scope", SCOPE_VERSION, "ESCO digital skills + O*NET IT categories + GitHub Explore", scopeSha(), "derived from the datasets listed", csTotal, now);
        if (exploreZip != null) {
            jdbc.update(metaSql, "GitHub Explore", exploreZip.getFileName().toString().replaceAll("\\.zip$", ""), exploreZip.getFileName().toString(), exploreSha,
                "CC BY 4.0 (GitHub, Inc.)", exploreCount, now);
        }
    }

    private static String scopeSha() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(("cs-scope-v" + SCOPE_VERSION).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    /**
     * Brings a catalogue imported BEFORE the computing scope existed (or under an older scope version) up to date, in place: nothing is deleted and no
     * skill id changes, so profiles, documents and projects that point at skills keep working. Marks which skills are in scope and adds the GitHub
     * Explore topics. Returns false when there was nothing to do.
     */
    public boolean syncScope(Path rawDir, Consumer<String> log) throws Exception {
        List<String> marker = jdbc.query("select version from catalog_meta where dataset = 'CS scope'", (rs, i) -> rs.getString(1));
        if (!marker.isEmpty() && SCOPE_VERSION.equals(marker.get(0))) return false;
        Path escoZip = find(rawDir, "esco*.zip", "ESCO*.zip");
        Path onetZip = find(rawDir, "onet*.zip", "db_*_csv.zip");
        if (escoZip == null || onetZip == null || isEmpty()) return false;
        log.accept("Applying the computing scope to the existing catalogue ...");
        List<Draft> drafts = new ArrayList<>();
        Map<String, Integer> keyIndex = new HashMap<>();
        readOnet(onetZip, drafts, keyIndex, m -> { });
        readEsco(escoZip, drafts, keyIndex, m -> { });
        Path exploreZip = find(rawDir, "github-explore*.zip", "explore*.zip");
        int exploreCount = exploreZip == null ? 0 : readExplore(exploreZip, drafts, keyIndex, log);
        CatalogQuality.Outcome quality = CatalogQuality.apply(drafts);
        log.accept("  Quality gate: " + quality.stats());
        String exploreSha = exploreZip == null ? null : sha256(exploreZip);

        Map<String, Long> byEsco = new HashMap<>(), byOnet = new HashMap<>(), byKey = new HashMap<>();
        jdbc.query("select id, esco_uri, onet_key, label_key from skills order by id", rs -> {
            long id = rs.getLong(1);
            if (rs.getString(2) != null) byEsco.put(rs.getString(2), id);
            if (rs.getString(3) != null) byOnet.putIfAbsent(rs.getString(3), id);
            byKey.putIfAbsent(rs.getString(4), id);
        });
        Set<String> haveAlias = new HashSet<>();
        jdbc.query("select skill_id, alias_key from skill_aliases", rs -> { haveAlias.add(rs.getLong(1) + "|" + rs.getString(2)); });
        Long maxId = jdbc.queryForObject("select coalesce(max(id), 0) from skills", Long.class);
        long[] nextId = {maxId == null ? 0 : maxId};

        int[] counters = new int[2];
        tx.executeWithoutResult(status -> {
            if (!marker.isEmpty()) jdbc.update("update skills set is_cs = false where is_cs = true");     // an older scope: removed items must really leave it
            Set<Long> inScope = new HashSet<>();
            List<Object[]> newSkills = new ArrayList<>(), newAliases = new ArrayList<>(), renames = new ArrayList<>();
            for (Draft d : drafts) {
                String labelKey = TextNorm.compactKey(TextNorm.stripParenthetical(d.label));
                Long sid = d.escoUri != null ? byEsco.get(d.escoUri) : null;
                if (sid == null && d.onetKey != null) sid = byOnet.get(d.onetKey);
                if (sid == null) sid = byKey.get(labelKey);
                if (sid == null) {
                    if (!d.cs) continue;
                    sid = ++nextId[0];
                    newSkills.add(new Object[] {sid, cut(d.label, 255), cut(labelKey, 255), d.kind.name(), d.category == null || d.category.isEmpty() ? null : cut(d.category, 255),
                        d.description, d.reuseLevel, d.hot, d.popularity, true});
                    byKey.putIfAbsent(labelKey, sid);
                    counters[0]++;
                }
                if (d.cs) {
                    inScope.add(sid);
                    if (d.renamed) renames.add(new Object[] {cut(d.label, 255), cut(labelKey, 255), d.kind.name(), sid});
                }
                d.addAlias(d.label);
                if (!d.cs) continue;
                for (Map.Entry<String, String> a : d.aliases.entrySet()) {
                    String key = cut(a.getKey(), 255);
                    if (haveAlias.add(sid + "|" + key)) { newAliases.add(new Object[] {sid, cut(a.getValue(), 255), key}); counters[1]++; }
                }
            }
            batch("insert into skills (id,label,label_key,kind,category,description,reuse_level,is_hot,popularity,is_cs) values (?,?,?,?,?,?,?,?,?,?)", newSkills);
            batch("insert into skill_aliases (skill_id,alias,alias_key) values (?,?,?)", newAliases);
            for (Object[] r : renames) jdbc.update("update skills set label = ?, label_key = ?, kind = ? where id = ?", r);
            List<Long> ids = new ArrayList<>(inScope);
            for (int start = 0; start < ids.size(); start += 1000) {
                List<Long> chunk = ids.subList(start, Math.min(ids.size(), start + 1000));
                jdbc.update("update skills set is_cs = true where id in (" + String.join(",", java.util.Collections.nCopies(chunk.size(), "?")) + ")", chunk.toArray());
            }
            Timestamp now = Timestamp.valueOf(LocalDateTime.now(ZoneOffset.UTC));
            if (marker.isEmpty()) {
                writeScopeMeta(exploreZip, exploreSha, exploreCount, inScope.size(), now);
            } else {
                jdbc.update("update catalog_meta set version = ?, record_count = ?, sha256 = ? where dataset = 'CS scope'", SCOPE_VERSION, inScope.size(), scopeSha());
                if (exploreZip != null && jdbc.queryForObject("select count(*) from catalog_meta where dataset = 'GitHub Explore'", Long.class) == 0) {
                    jdbc.update("insert into catalog_meta (dataset,version,source_file,sha256,license,record_count,imported_at) values (?,?,?,?,?,?,?)", "GitHub Explore",
                        exploreZip.getFileName().toString().replaceAll("\\.zip$", ""), exploreZip.getFileName().toString(), exploreSha, "CC BY 4.0 (GitHub, Inc.)", exploreCount, now);
                }
            }
            log.accept("  " + inScope.size() + " skills in the computing scope; " + counters[0] + " skills and " + counters[1] + " aliases added");
        });
        return true;
    }

    private static long pair(int a, int b) { return ((long) a << 32) | (b & 0xFFFFFFFFL); }

    /** Both directions; the stronger evidence wins. Ids are 1-based positions, as written to the database. */
    private static void offer(Map<Long, Rel> best, int a, int b, double strength, String source) {
        for (long key : new long[] {pair(a + 1, b + 1), pair(b + 1, a + 1)}) {
            Rel current = best.get(key);
            if (current == null || current.strength() < strength) best.put(key, new Rel(strength, source));
        }
    }

    private void batch(String sql, List<Object[]> rows) {
        for (int start = 0; start < rows.size(); start += BATCH) jdbc.batchUpdate(sql, rows.subList(start, Math.min(rows.size(), start + BATCH)));
    }

    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
