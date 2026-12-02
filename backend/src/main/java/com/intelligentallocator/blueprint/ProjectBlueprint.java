package com.intelligentallocator.blueprint;

import com.intelligentallocator.blueprint.Blueprint.Feature;
import com.intelligentallocator.blueprint.Blueprint.Phase;
import com.intelligentallocator.blueprint.Blueprint.Source;
import com.intelligentallocator.blueprint.Blueprint.Step;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns a project brief into a plan that belongs to <em>that</em> project. Nothing is looked up at run time and nothing is random: the same brief always
 * gives the same blueprint. The model, and where each part comes from:
 * <ol>
 *   <li><b>Priority: MoSCoW with the DSDM effort rule</b> (Must / Should / Could / Won't). The employer can mark a line ("must", "optional", "won't have");
 *       an unmarked list is read as written in order of importance and split 60% / 20% / 20% of the effort. Time that is short is cut from the Could items
 *       first, then the Should items; Must items are never cut.</li>
 *   <li><b>Order: dependencies first, then priority.</b> A feature that needs another (sign-in before "my orders", data before reports, orders before payment) comes
 *       after it, and a provider inherits the priority of the most important feature that needs it, so a Could item never blocks a Must item. Among the features
 *       that are ready, Must goes before Should before Could, and the riskiest goes first.</li>
 *   <li><b>Walking skeleton</b> (Cockburn): before any feature, one thin slice runs end to end and is deployed.</li>
 *   <li><b>Risk first</b> (Disciplined Agile "prove architecture early"): a Must or Should feature that depends on a payment, an outside service, real-time or
 *       similar gets a short spike before it is built.</li>
 *   <li><b>Project type:</b> a web app, an API, a machine-learning project, a mobile app, a data pipeline and a command-line tool each get their own groundwork,
 *       checks and release steps instead of one template.</li>
 * </ol>
 * The hours are an <b>estimate by rule</b>, not a measurement: a feature costs 8 hours (up to 16 when it mentions logins, payments, reports and similar), each
 * skill adds set-up time, testing is 20% + 10% + 5% of the build, and 15% is added for the unexpected. These shares are judgement. The employer can change every
 * task afterwards, and the notes in the result say which numbers were used.
 */
public final class ProjectBlueprint {
    private ProjectBlueprint() {}

    public record Req(String label, boolean must, int minLevel) {}

    public record Input(String title, String description, List<Req> requirements, int teamSize, int hoursPerWeek, LocalDate start, LocalDate end) {}

    /** Where reference links come from; the blueprint itself never touches the network. */
    public interface Sources {
        List<Source> forStep(String id);
        List<Source> forSkill(String label);
    }

    public static final double FEATURE_HOURS = 8.0, CONTINGENCY = 0.15, MAX_SUSTAINED_HOURS_PER_WEEK = 40, USABLE_SHARE = 0.85;
    static final int MAX_FEATURES = 8;

    private static final Pattern BULLET = Pattern.compile("^\\s*(?:[-*•●▪]|\\d{1,2}[.)])\\s+");
    private static final Pattern SPLIT = Pattern.compile("(?<=[.!?])\\s+|\\R+");
    private static final Pattern COMPLEX = Pattern.compile("(?i)\\b(api|payment|pay|auth\\w*|login|sign[- ]?in|report\\w*|dashboard|notif\\w*|e-?mail|search|upload\\w*|export|import|admin\\w*|roles?|integrat\\w*|real[- ]?time|chat|schedul\\w*|analytics|recommend\\w*)\\b");
    /** Sentences about how the work is done (securing, packaging, testing) are phases of their own, not features. */
    private static final Pattern HOW = Pattern.compile("(?i)^(secure|package|deploy|containeri[sz]e|dockeri[sz]e|document|test|ensure|make sure|use|using|write tests)\\b.*");
    private static final Pattern FILLER = Pattern.compile("(?i)^(the (project|system|app|application|platform) (is|will be|should be)|this (project|system)|we (need|want|are looking)|looking for|requirements?:?|overview:?|goal:?)\\b.*");

    private static final Pattern WONT = Pattern.compile("(?i)won[’']?t[- ]have|\\bwon[’']?t\\b|out of scope|not now|future work|phase 2|\\bv2\\b|\\[wont\\]");
    private static final Pattern COULD = Pattern.compile("(?i)could[- ]have|optional|nice[- ]to[- ]have|if (?:there is |we have )?time|bonus|stretch goal|low priority|\\bp3\\b|\\[could\\]|\\(could\\)");
    private static final Pattern SHOULD = Pattern.compile("(?i)should[- ]have|important|medium priority|\\bp2\\b|\\[should\\]|\\(should\\)");
    private static final Pattern MUST = Pattern.compile("(?i)must[- ]have|\\bmust\\b|essential|critical|mandatory|high priority|\\bp1\\b|\\[must\\]|\\(must\\)");
    private static final Pattern TAG_PREFIX = Pattern.compile("(?i)^\\s*(?:[\\[(]\\s*(?:must|should|could|won[’']?t|wont|optional|nice to have|stretch)(?:[- ]have)?\\s*[\\])]|(?:must|should|could|won[’']?t)[- ]have\\s*[:\\-–])\\s*[:\\-–]?\\s*");
    private static final Pattern TAG_SUFFIX = Pattern.compile("(?i)\\s*[\\[(]\\s*(?:optional|must|should|could|won[’']?t|nice to have|stretch)(?:[- ]have)?\\s*[\\])]\\s*$");

    private static final Pattern RISKY = Pattern.compile("(?i)\\b(payments?|pay|stripe|paypal|razorpay|integrat\\w*|third[- ]party|external|real[- ]?time|websockets?|oauth|sso|sms|gps|maps?|machine learning|ml|scrap\\w*|migrat\\w*|blockchain|video|streaming|ocr|voice|speech)\\b");
    private static final Pattern PROVIDES_AUTH = Pattern.compile("(?i)\\b(login|log in|sign[- ]?in|sign[- ]?up|register|registration|authenticat\\w*|accounts?|roles?|permissions?)\\b");
    private static final Pattern PROVIDES_DATA = Pattern.compile("(?i)\\b(adds?|adding|creates?|creating|manages?|managing|records?|recording|stores?|storing|tracks?|tracking|imports?|upload\\w*|submits?|enters?|catalog(?:ue)?|crud|inventory|listing)\\b");
    private static final Pattern PROVIDES_ORDER = Pattern.compile("(?i)\\b(cart|checkout|place an? orders?|placing orders?|booking|reservations?)\\b");
    private static final Pattern NEEDS_AUTH = Pattern.compile("(?i)\\b(my|own|their|personal|profile|history|admin\\w*|staff|role[- ]based|private|per[- ]user)\\b");
    private static final Pattern NEEDS_DATA = Pattern.compile("(?i)\\b(reports?|export\\w*|analytics|dashboard|charts?|statistics|summar\\w*|search|filter\\w*|recommend\\w*|insights?|notif\\w*|remind\\w*|alerts?)\\b");
    private static final Pattern NEEDS_ORDER = Pattern.compile("(?i)\\b(payments?|pay|invoices?|receipts?|refunds?)\\b");

    // ------------------------------------------------------------------------------------------------------------------- project type
    enum Arch {
        WEB("Web application"), API("Backend service or API"), ML("Machine-learning project"), MOBILE("Mobile app"), DATA("Data pipeline"), TOOL("Automation or command-line tool");
        final String label;
        Arch(String label) { this.label = label; }
    }
    private static final Pattern ML = Pattern.compile("(?i)\\b(machine learning|deep learning|neural\\w*|dataset|classif\\w+|predict\\w*|nlp|tensorflow|pytorch|scikit[- ]?learn|sklearn|computer vision|forecast\\w*|model training|train(?:ing)? (?:a |the )?model|recogni[sz]\\w+)\\b");
    private static final Pattern MOBILE = Pattern.compile("(?i)\\b(android|ios|iphone|flutter|react native|kotlin|swiftui|mobile app|mobile application)\\b");
    private static final Pattern DATA = Pattern.compile("(?i)\\b(etl|data pipeline|pipeline|data warehouse|ingest\\w*|airflow|spark|batch job|scrap\\w+)\\b");
    private static final Pattern API = Pattern.compile("(?i)\\b(rest(?:ful)?|api|endpoints?|microservices?|backend|webhooks?|graphql)\\b");
    private static final Pattern UI = Pattern.compile("(?i)\\b(ui|screens?|pages?|frontend|front[- ]end|dashboard|website|web app|interface|react|angular|vue|forms?)\\b");
    private static final Pattern TOOL = Pattern.compile("(?i)\\b(cli|command[- ]line|scripts?|automat\\w+|bot|cron)\\b");

    static Arch detect(String text) {
        String t = text == null ? "" : text;
        long ml = ML.matcher(t).results().count(), mobile = MOBILE.matcher(t).results().count(), data = DATA.matcher(t).results().count();
        long api = API.matcher(t).results().count(), ui = UI.matcher(t).results().count(), tool = TOOL.matcher(t).results().count();
        if (ml >= 1 && ml >= mobile && ml >= data) return Arch.ML;
        if (mobile >= 1) return Arch.MOBILE;
        if (data >= 1 && data >= tool) return Arch.DATA;
        if (api >= 2 && ui == 0) return Arch.API;
        if (tool >= 1 && ui == 0 && api < 2) return Arch.TOOL;
        return Arch.WEB;
    }

    // ------------------------------------------------------------------------------------------------------------------- features
    enum Prio {
        MUST, SHOULD, COULD, WONT;
        int rank() { return ordinal(); }
    }

    private static final class Draft {
        final int index;
        final String title;
        final Prio explicit;
        final double hours;
        final boolean risky;
        final Set<String> provides = new LinkedHashSet<>(), needs = new LinkedHashSet<>();
        final List<Draft> dependsOn = new ArrayList<>();
        Prio prio;
        String note = "";
        boolean included = true;

        Draft(int index, String title, Prio explicit, double hours, boolean risky) { this.index = index; this.title = title; this.explicit = explicit; this.hours = hours; this.risky = risky; }
    }

    static double quarter(double hours) { return Math.max(0.25, Math.round(hours * 4) / 4.0); }

    private static Prio markerOf(String s) {
        if (WONT.matcher(s).find()) return Prio.WONT;
        if (COULD.matcher(s).find()) return Prio.COULD;
        if (SHOULD.matcher(s).find()) return Prio.SHOULD;
        if (MUST.matcher(s).find()) return Prio.MUST;
        return null;
    }

    private static String cleanTitle(String s) {
        String c = TAG_PREFIX.matcher(s).replaceFirst("");
        c = TAG_SUFFIX.matcher(c).replaceFirst("").trim();
        return c.isEmpty() ? s : c;
    }

    /** The things the brief asks for, one per bullet, line or sentence (at most eight), with any priority the employer wrote; a brief that names none gives one. */
    private static List<Draft> parse(String description) {
        String text = description == null ? "" : description;
        boolean listed = text.lines().filter(l -> BULLET.matcher(l).find()).count() >= 2;       // with a bullet list, the list is the feature list
        List<Draft> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String raw : SPLIT.split(text)) {
            if (listed && !BULLET.matcher(raw).find()) continue;
            String s = BULLET.matcher(raw).replaceFirst("").trim();
            if (s.endsWith(".") || s.endsWith(";") || s.endsWith(":")) s = s.substring(0, s.length() - 1).trim();
            Prio explicit = markerOf(s);
            String clean = cleanTitle(s);
            int words = clean.isEmpty() ? 0 : clean.split("\\s+").length;
            if (words < (listed ? 2 : 3) || clean.length() > 220 || FILLER.matcher(clean).matches() || HOW.matcher(clean).matches()) continue;
            String title = clean.length() > 90 ? clean.substring(0, 87).trim() + "..." : clean;
            title = Character.toUpperCase(title.charAt(0)) + title.substring(1);
            if (!seen.add(title.toLowerCase(Locale.ROOT))) continue;
            out.add(new Draft(out.size(), title, explicit, featureHours(clean), RISKY.matcher(clean).find()));
            if (out.size() >= MAX_FEATURES) break;
        }
        if (out.isEmpty()) out.add(new Draft(0, "The core of the project, as described in the brief", null, FEATURE_HOURS, false));
        return out;
    }

    /** The feature titles in the brief, without their priorities (kept for callers that only need the list). */
    public static List<String> features(String description) { return parse(description).stream().map(d -> d.title).toList(); }

    static double featureHours(String feature) {
        long hits = COMPLEX.matcher(feature).results().map(m -> m.group().toLowerCase(Locale.ROOT)).distinct().count();
        return FEATURE_HOURS * Math.min(2.0, 1 + 0.25 * hits);
    }

    private static void assignPriorities(List<Draft> ds, List<String> notes) {
        boolean anyMarked = ds.stream().anyMatch(d -> d.explicit != null);
        if (anyMarked) {
            for (Draft d : ds) d.prio = d.explicit != null ? d.explicit : Prio.MUST;
            notes.add("Priorities are the ones written in the brief; a line with no mark is treated as a must-have.");
            return;
        }
        List<Draft> live = ds;
        if (live.size() <= 2) { for (Draft d : ds) d.prio = Prio.MUST; return; }
        double total = ds.stream().mapToDouble(d -> d.hours).sum(), cum = 0;
        for (Draft d : ds) {
            cum += d.hours;
            double share = cum / total;
            d.prio = d.index == 0 || share <= 0.60 ? Prio.MUST : share <= 0.80 ? Prio.SHOULD : Prio.COULD;
        }
        notes.add("No priorities were written, so the list is read as being in order of importance and split 60% must, 20% should, 20% could of the effort (the DSDM rule). Mark lines \"must\", \"optional\" or \"won't have\" to change that.");
    }

    private static void capabilities(Draft d) {
        if (PROVIDES_AUTH.matcher(d.title).find()) d.provides.add("auth");
        if (PROVIDES_DATA.matcher(d.title).find()) d.provides.add("data");
        if (PROVIDES_ORDER.matcher(d.title).find()) d.provides.add("order");
        if (NEEDS_AUTH.matcher(d.title).find()) d.needs.add("auth");
        if (NEEDS_DATA.matcher(d.title).find()) d.needs.add("data");
        if (NEEDS_ORDER.matcher(d.title).find()) d.needs.add("order");
        if (d.provides.contains("auth")) d.needs.remove("auth");          // "sign in and see my orders" is where signing in is built, so it needs nothing before it
    }

    private static boolean reaches(Draft from, Draft target) {
        for (Draft x : from.dependsOn) if (x == target || reaches(x, target)) return true;
        return false;
    }

    /** A feature depends on the first feature that only provides what it needs; a feature that provides sign-in depends on nothing, and no cycle is ever created. */
    private static void link(List<Draft> ds) {
        for (Draft d : ds) capabilities(d);
        for (String tag : List.of("auth", "data", "order")) {
            Draft provider = ds.stream().filter(d -> d.provides.contains(tag) && !d.needs.contains(tag)).findFirst().orElse(null);
            if (provider == null) continue;
            for (Draft d : ds) {
                if (d == provider || !d.needs.contains(tag) || d.provides.contains(tag) || d.provides.contains("auth")) continue;
                if (!reaches(provider, d) && !d.dependsOn.contains(provider)) d.dependsOn.add(provider);
            }
        }
    }

    /** A provider is at least as important as the most important feature that needs it, so a Could item can never hold up a Must item. */
    private static void promote(List<Draft> ds) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Draft d : ds) for (Draft p : d.dependsOn) if (p.prio.rank() > d.prio.rank() && d.prio != Prio.WONT) {
                p.prio = d.prio;
                p.note = "Needed first by \"" + d.title + "\", so it takes that priority";
                changed = true;
            }
        }
    }

    private static List<Draft> order(List<Draft> build) {
        List<Draft> out = new ArrayList<>(), remaining = new ArrayList<>(build);
        Comparator<Draft> pick = Comparator.<Draft>comparingInt(d -> d.prio.rank()).thenComparingInt(d -> d.risky ? 0 : 1).thenComparingInt(d -> d.index);
        while (!remaining.isEmpty()) {
            List<Draft> ready = remaining.stream().filter(d -> d.dependsOn.stream().noneMatch(remaining::contains)).toList();
            Draft next = (ready.isEmpty() ? remaining : ready).stream().min(pick).orElseThrow();
            out.add(next);
            remaining.remove(next);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------------------------- the plan
    @SafeVarargs
    private static List<Source> merge(List<Source>... lists) {
        List<Source> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (List<Source> l : lists) for (Source s : l) if (seen.add(s.url())) out.add(s);
        return out;
    }

    private record Ctx(Input in, Sources src, Arch arch, List<Req> must, List<Req> nice, List<Source> mustSources, String stack, double setup,
                       List<Draft> all, List<Draft> wont) {}

    private record Built(List<Phase> phases, double subtotal, double buildTotal) {}

    private static Step step(String id, String phase, String title, String description, String doneWhen, double hours, String priority, List<Source> sources) {
        return new Step(id, phase, title, description, doneWhen, quarter(hours), priority, sources);
    }

    private static String names(List<Draft> ds) { return ds.isEmpty() ? "nothing" : String.join("; ", ds.stream().map(d -> d.title).toList()); }

    private static String buildHow(Arch a) {
        return switch (a) {
            case API -> "Build this end to end (data, logic and the endpoint, with its errors), with a test for the main path and for the main failure.";
            case ML -> "Run it as an experiment: change one thing, measure on the validation set, keep the change only if the metric improves, and write down what you tried.";
            case MOBILE -> "Build this end to end (data, logic and screen), with a test for the main path, and try it on a device before calling it done.";
            case DATA -> "Build this end to end (read, transform, write), with a data-quality check, and make sure running it twice gives the same result.";
            case TOOL -> "Build this end to end (the command, how it reads its input, what it prints), and try a bad input before calling it done.";
            default -> "Build this end to end (data, logic and screen or interface), with a test for the main path. Take the acceptance criteria from the user story.";
        };
    }

    private static Built assemble(Ctx c, List<Draft> ordered) {
        Arch arch = c.arch();
        Sources src = c.src();
        int f = ordered.size();
        boolean a = true;

        List<Step> structure = new ArrayList<>();
        structure.add(step("repo", "structure", "Create the repository, the branching rule and the commit convention", "Create the repository, protect the main branch, agree a small branching workflow and a commit message format so history stays readable.",
            "The repository exists, the rules are in the README, and every team member can push a branch.", 2.0, "ESSENTIAL", src.forStep("structure")));
        switch (arch) {
            case ML -> {
                structure.add(step("ml-metric", "structure", "Turn the goal into a measurable task and choose the success metric", "Write down what the model predicts, for whom, what a wrong answer costs, and the one metric (for example F1 or mean absolute error) and target value that count as success.",
                    "One sentence states the task, the metric and the target, agreed with the employer.", 3.0, "ESSENTIAL", src.forStep("ml-metric")));
                structure.add(step("ml-data", "structure", "Collect and inspect the data, then split it before modelling", "Gather the dataset, check its size, balance, missing values and duplicates, and split it into training, validation and test sets before looking at any result. The test set stays untouched until the end.",
                    "The data is described in a short note and the three splits are saved and reproducible with a fixed seed.", 5.0, "ESSENTIAL", src.forStep("ml-data")));
            }
            case API -> structure.add(step("api-contract", "structure", "Write the API contract first: endpoints, request and response shapes, errors, sign-in", "Describe every endpoint in an OpenAPI file before coding, so the client and the server can be built against the same agreement.",
                "The contract file is reviewed and agreed, and a mock of it can be called.", 3.0, "ESSENTIAL", src.forStep("api-contract")));
            case DATA -> structure.add(step("data-spec", "structure", "Define the inputs, the outputs and the data-quality rules", "List where the data comes from, its format, how often it arrives, what the output looks like, and the rules a record must pass (types, ranges, no duplicates).",
                "A one-page specification of inputs, outputs and quality rules is agreed.", 3.0, "ESSENTIAL", src.forStep("data-quality")));
            case TOOL -> structure.add(step("tool-spec", "structure", "Write down what is done by hand today and what correct output looks like", "Describe the manual steps, the inputs, the output and two or three real examples with their expected results.",
                "Example inputs and their expected outputs are saved and everyone agrees they are right.", 2.0, "ESSENTIAL", src.forStep("tool-spec")));
            default -> { }
        }
        structure.add(step("architecture", "structure", "Draw the architecture and record the key decisions", "Sketch the system at two levels (who uses it and what it connects to; the main parts inside it) and write one short decision record for each important choice, such as the database or the framework.",
            "A context diagram, a container diagram and at least one decision record are in the repository.", 3 + 0.25 * f, "ESSENTIAL", src.forStep("architecture")));
        structure.add(step("scaffold", "structure", "Set up the project with " + c.stack(), "Generate the project skeleton with the chosen technologies, run it once, and add the folder layout the team will use. " + (c.must().isEmpty() ? "" : "Skills needed here: " + c.stack() + ". "),
            "The empty application starts, one example test passes, and everybody can run it from the README.", 2 + c.setup(), "ESSENTIAL", merge(c.mustSources(), src.forStep("structure"))));
        structure.add(step("environments", "structure", "Set up configuration, environments and the automatic build", "Keep settings and secrets out of the code, add a development and a production configuration, and make every push build and test automatically.",
            "A push to the repository triggers a build that runs the tests.", 3.0, "ESSENTIAL", src.forStep("environments")));
        String skeletonText = switch (arch) {
            case ML -> "Build the simplest possible model (a majority-class or mean predictor), run it on the validation set, print the metric and save the result. Every later model must beat this number.";
            case DATA -> "Run one real record through read, transform and write, on the machine where it will run, so the whole chain is proven before the details are added.";
            case TOOL -> "Make the command run on one real example from start to finish on a clean machine, even if it only does the simplest case.";
            case MOBILE -> "Show one real screen backed by real data on a real device, and install it from the build pipeline, before adding anything else.";
            case API -> "Make one real endpoint answer through the whole chain (request, logic, database, response) and deploy it to a test environment.";
            default -> "Make one thin slice work from the screen to the database and deploy it to a test environment, before any feature is built. Everything after this is added to something that already runs.";
        };
        structure.add(step("skeleton", "structure", arch == Arch.ML ? "Baseline end to end: a trivial model, the metric and a saved result" : "Walking skeleton: one thin slice working end to end and deployed", skeletonText,
            arch == Arch.ML ? "The baseline metric is recorded and the run is reproducible from the README." : "The slice runs in a test environment from a clean checkout, built by the automatic build.", 4.0, "ESSENTIAL", src.forStep("skeleton")));

        List<Draft> must = ordered.stream().filter(d -> d.prio == Prio.MUST).toList();
        List<Draft> should = ordered.stream().filter(d -> d.prio == Prio.SHOULD).toList();
        List<Draft> could = ordered.stream().filter(d -> d.prio == Prio.COULD).toList();
        List<Step> planning = new ArrayList<>();
        planning.add(step("stories", "features", "Turn the brief into user stories with acceptance criteria", "For each feature write who needs it, what they do and how you will know it works. Features found in the brief: " + String.join("; ", ordered.stream().map(d -> d.title).toList()) + ".",
            "Every feature has at least two acceptance criteria that someone else can check.", 1 + 0.75 * f, "ESSENTIAL", src.forStep("features")));
        planning.add(step("mvp", "features", "Confirm the priorities and the build order with the employer",
            "Must (built first, never cut): " + names(must) + ". Should (built next): " + names(should) + ". Could (only if time remains): " + names(could) + ". Not this time: " + names(c.wont()) + ".",
            "The Must list and the order are agreed with the employer in writing.", 1.0, "ESSENTIAL", src.forStep("prioritise")));
        planning.add(step("design", "features", arch == Arch.ML ? "Design the features, the model options and how results will be compared" : "Design the data model and the interface",
            arch == Arch.ML ? "List the input fields the model will use, two or three model families to try in order of simplicity, and how every run will be logged so results can be compared."
                : "List the data the application stores and the operations it offers, and write them down before building so the pieces fit.",
            "A data model and a list of operations (with inputs, outputs and errors) are agreed.", 2 + 0.75 * f, "ESSENTIAL", merge(src.forStep("data"), src.forStep("api"))));

        List<Step> build = new ArrayList<>();
        double buildTotal = 0;
        for (Draft d : ordered) {
            if (d.risky && d.prio != Prio.COULD) {
                build.add(step("spike-" + (d.index + 1), "build", "De-risk first: prove the hardest part of \"" + d.title + "\" works",
                    "This feature depends on something outside your control (a payment, an outside service, real-time behaviour or similar). Spend a short, fixed time proving the riskiest part works with throwaway code, so surprises come now and not at the end.",
                    "A small demo shows the risky part working, or the team knows it does not and has told the employer.", 3.0, d.prio.name(), src.forStep("spike")));
            }
        }
        int n = 0;
        for (Draft d : ordered) {
            n++;
            double h = quarter(d.hours);
            buildTotal += h;
            String needs = d.dependsOn.isEmpty() ? "" : " Needs first: " + String.join("; ", d.dependsOn.stream().map(x -> x.title).toList()) + ".";
            String label = d.prio == Prio.MUST ? "Must" : d.prio == Prio.SHOULD ? "Should" : "Could";
            build.add(step("build-" + (d.index + 1), "build", "[" + label + "] Build feature " + n + " of " + f + ": " + d.title, buildHow(arch) + needs,
                arch == Arch.ML ? "The metric on the validation set beats the baseline, or the notes say why it could not." : "The acceptance criteria for this feature pass and the code is merged.", h, d.prio.name(),
                merge(c.mustSources().stream().limit(3).toList(), src.forStep("build"))));
        }

        List<Step> quality = new ArrayList<>();
        quality.add(step("tests", "quality", "Write automated tests for what was built", "Cover the main path and the main failure of every feature with unit tests, and keep them fast.",
            "The test suite passes on every push.", Math.max(3, 0.20 * buildTotal), "ESSENTIAL", src.forStep("quality")));
        switch (arch) {
            case ML -> quality.add(step("ml-eval", "quality", "Evaluate once on the held-out test set and study the errors", "Run the chosen model on the test set one time only, report the metric with its spread, and read the worst mistakes to learn what to fix next.",
                "The test-set result and a short error analysis are written down.", 3.0 + 0.1 * buildTotal, "ESSENTIAL", src.forStep("ml-eval")));
            case API -> quality.add(step("api-load", "quality", "Load-test the busiest endpoint and set a response-time target", "Send realistic traffic to the busiest endpoint, find the slowest part and agree a target response time.",
                "A load-test result and an agreed target are in the repository.", 2.5, "SHOULD", src.forStep("api-load")));
            case MOBILE -> quality.add(step("mobile-devices", "quality", "Test on real devices: small and large screens, no network, interruptions", "Run the app on at least two real devices or emulators, switch the network off, rotate the screen and take a phone call in the middle.",
                "A checklist of device tests is filled in and nothing crashes.", 3.0, "ESSENTIAL", src.forStep("mobile-devices")));
            case DATA -> quality.add(step("data-quality", "quality", "Make it repeatable and check the data", "Run the pipeline twice on the same input and compare the outputs, and add checks for the quality rules that stop a bad run before it writes anything.",
                "Two runs give identical output and a deliberately broken record is rejected.", 3.0, "ESSENTIAL", src.forStep("data-quality")));
            case TOOL -> quality.add(step("tool-edge", "quality", "Try bad input: missing file, empty file, no network, run twice", "Feed the tool every wrong input you can think of and make sure it explains the problem instead of crashing or doing damage.",
                "Each bad case ends with a clear message and no half-written output.", 2.5, "ESSENTIAL", src.forStep("tool-edge")));
            default -> { }
        }
        quality.add(step("integration", "quality", "Test the parts together and fix defects", "Run the whole application, try each user story by hand, and fix what breaks.",
            "Every Must story works end to end and no known defect is left open.", Math.max(2, 0.10 * buildTotal), "ESSENTIAL", src.forStep("quality")));
        quality.add(step("review", "quality", "Review and clean up the code", "Have someone else read the changes, remove dead code and make names clear.",
            "Every change was reviewed by a second person.", Math.max(1.5, 0.05 * buildTotal), "SHOULD", src.forStep("quality")));

        List<Step> release = new ArrayList<>();
        release.add(step("security", "release", "Review the security of the application", "Check sign-in, permissions, input handling and stored secrets against a standard checklist, and fix what it finds.",
            "The checklist is filled in and no high-risk finding is open.", 2 + 0.05 * buildTotal, "MUST", src.forStep("security")));
        switch (arch) {
            case MOBILE -> release.add(step("mobile-store", "release", "Build a signed release and distribute a beta", "Create the signing key, build a release version, fill in the store listing and send a beta to a few real users.",
                "A signed build is installed by at least two people outside the team.", 4.0, "MUST", src.forStep("mobile-store")));
            case ML -> {
                release.add(step("ml-serve", "release", "Package the model with its preprocessing so it runs the same everywhere", "Save the trained model together with the exact data preparation, pin the library versions, and run a prediction from a clean machine.",
                    "A prediction made on a clean machine matches the one made during development.", 3.0, "MUST", src.forStep("ml-serve")));
                release.add(step("ml-monitor", "release", "Record inputs and predictions and watch for drift", "Log what goes in and what comes out (without personal data) and add a simple check that warns when the inputs stop looking like the training data.",
                    "A warning appears when a deliberately odd input batch is sent.", 2.0, "SHOULD", src.forStep("ml-serve")));
            }
            default -> {
                release.add(step("deploy", "release", "Package and deploy it", "Build a release, package it so it runs the same way everywhere, deploy it to a test environment and write the run instructions.",
                    "The release runs from the instructions on a clean machine.", 3.0, "ESSENTIAL", src.forStep("release")));
                if (arch == Arch.DATA) release.add(step("data-schedule", "release", "Schedule it and alert when a run fails", "Run it on a timetable and make a failed run send a message to a person.",
                    "A deliberately failed run produces an alert.", 2.0, "MUST", src.forStep("release")));
                release.add(step("observe", "release", "Add logging and a health check", "Log what matters without logging secrets, and add a way to tell whether the application is alive.",
                    "A failed request leaves a readable log line, and the health check answers.", 1.5, "SHOULD", src.forStep("release")));
            }
        }

        List<Step> handover = List.of(
            step("docs", "handover", "Write the README, run book and user guide", "Explain how to run it, how to use it, how it is built and what to do when it fails.",
                "A newcomer can run and use the project using only the documents.", 2 + 0.04 * buildTotal, "ESSENTIAL", src.forStep("handover")),
            step("demo", "handover", "Demonstrate it and collect the employer's acceptance", "Walk the employer through every Must story and write down what they accept and what they ask to change.",
                "The employer confirms the Must stories in writing.", 1.5, "ESSENTIAL", src.forStep("handover")),
            step("handover", "handover", "Hand over", "Transfer repository access, rotate any shared secrets, and write a short note on what went well, what did not and what comes next. List the Could items and anything left out for next time.",
                "The employer owns the repository and knows how to reach you for questions.", 1.0, "ESSENTIAL", src.forStep("handover")));

        List<Phase> phases = List.of(
            phase("structure", "1. Project structure", "A repository, an architecture and an empty application that builds, plus one thin slice running end to end.", structure),
            phase("features", "2. Plan the key features", "Know exactly what is being built, in what order, and what comes first when time is short.", planning),
            phase("build", "3. Build the features", "The Must features first, then Should, then Could, each after what it needs.", build),
            phase("quality", "4. Test and review", "What was built is tested and reviewed.", quality),
            phase("release", "5. Secure and release", "The project is safe enough to use and can be released.", release),
            phase("handover", "6. Document and hand over", "The employer can run it, use it and own it.", handover));
        return new Built(phases, phases.stream().mapToDouble(Phase::hours).sum(), buildTotal);
    }

    private static double perPerson(Built b, int team) {
        double overhead = 1 + Math.min(0.5, 0.1 * (team - 1));
        return b.subtotal() * (1 + CONTINGENCY) * overhead / team;
    }

    public static Blueprint generate(Input in, Sources src) {
        List<String> notes = new ArrayList<>();
        List<Draft> drafts = parse(in.description());
        assignPriorities(drafts, notes);
        link(drafts);
        promote(drafts);
        List<Draft> wont = drafts.stream().filter(d -> d.prio == Prio.WONT).toList();
        List<Draft> buildable = new ArrayList<>(drafts.stream().filter(d -> d.prio != Prio.WONT).toList());
        if (buildable.isEmpty()) {                                  // everything was marked "won't have": keep the plan usable instead of empty
            Draft core = new Draft(0, "The core of the project, as described in the brief", null, FEATURE_HOURS, false);
            core.prio = Prio.MUST;
            buildable.add(core);
            notes.add("Every line was marked \"won't have\", so the plan covers the core of the project only.");
        }
        List<Draft> ordered = order(buildable);

        List<Req> must = in.requirements().stream().filter(Req::must).toList();
        List<Req> nice = in.requirements().stream().filter(r -> !r.must()).toList();
        List<Source> mustSources = new ArrayList<>();
        for (Req r : must) mustSources.addAll(src.forSkill(r.label()));
        String stack = must.isEmpty() ? "the chosen stack" : String.join(", ", must.stream().limit(4).map(Req::label).toList());
        double setup = Math.min(12, must.stream().mapToDouble(r -> 3.0 * r.minLevel() / 3.0).sum() + nice.size() * 1.5);
        String typeText = in.title() + "\n" + in.description() + "\n" + String.join(" ", in.requirements().stream().map(Req::label).toList());
        Arch arch = detect(typeText);
        Ctx ctx = new Ctx(in, src, arch, must, nice, mustSources, stack, setup, drafts, wont);

        int team = Math.max(1, in.teamSize());
        int hoursGiven = Math.max(1, in.hoursPerWeek());
        Integer window = in.start() != null && in.end() != null ? (int) Math.max(1, Math.ceil((ChronoUnit.DAYS.between(in.start(), in.end()) + 1) / 7.0)) : null;

        Built full = assemble(ctx, ordered);
        double fullPerPerson = perPerson(full, team);
        List<Draft> keep = new ArrayList<>(ordered);
        Built chosen = full;
        boolean mustFits = true;
        if (window != null) {
            double capacity = USABLE_SHARE * hoursGiven * window;
            while (perPerson(chosen, team) > capacity) {
                Draft drop = null;
                for (Draft d : keep) if (d.prio != Prio.MUST && (drop == null || d.prio.rank() >= drop.prio.rank())) drop = d;       // lowest priority, and the latest of those
                if (drop == null) { mustFits = false; break; }
                keep.remove(drop);
                drop.included = false;
                drop.note = "Left for next time: the dates and hours do not hold it";
                chosen = assemble(ctx, keep);
            }
        }
        double subtotal = chosen.subtotal(), contingency = subtotal * CONTINGENCY, total = subtotal + contingency;
        double overhead = 1 + Math.min(0.5, 0.1 * (team - 1));
        double perPerson = total * overhead / team;

        int weeksAtGivenHours = (int) Math.max(1, Math.ceil(perPerson / hoursGiven));
        int recommendedHours = window != null ? (int) Math.max(2, Math.ceil(fullPerPerson / (USABLE_SHARE * window))) : hoursGiven;
        int weeks = window != null ? window : weeksAtGivenHours;
        int mustNeeded = window == null ? hoursGiven : (int) Math.max(2, Math.ceil(perPerson / (USABLE_SHARE * window)));
        boolean fits = window == null || (mustFits && mustNeeded <= MAX_SUSTAINED_HOURS_PER_WEEK);

        List<Feature> features = new ArrayList<>();
        for (Draft d : ordered) features.add(new Feature(d.title, d.prio.name(), quarter(d.hours), d.risky, d.dependsOn.stream().map(x -> x.title).toList(), d.included, d.note));
        for (Draft d : wont) features.add(new Feature(d.title, "WONT", quarter(d.hours), d.risky, List.of(), false, "Marked won't have this time"));

        notes.add(0, arch.label + " (read from the words in the brief and the skills); the groundwork, checks and release steps below are the ones that fit this kind of project.");
        notes.add(String.format(Locale.ROOT, "%d feature%s planned in this order: %s.", keep.size(), keep.size() == 1 ? "" : "s", String.join(" > ", keep.stream().map(d -> d.title).toList())));
        List<Draft> promoted = drafts.stream().filter(d -> !d.note.isEmpty() && d.included && d.note.startsWith("Needed first")).toList();
        if (!promoted.isEmpty()) notes.add("Built earlier than listed because other features need them first: " + names(promoted) + ".");
        long spikes = keep.stream().filter(d -> d.risky && d.prio != Prio.COULD).count();
        if (spikes > 0) notes.add(spikes + " risky feature" + (spikes == 1 ? " gets" : "s get") + " a short proof-of-concept step first, so surprises come early.");
        List<Draft> left = ordered.stream().filter(d -> !d.included).toList();
        if (!left.isEmpty()) notes.add("Left for next time so the Must work fits the dates and hours: " + names(left) + ".");
        if (!wont.isEmpty()) notes.add("Marked won't have this time: " + names(wont) + ".");
        notes.add(String.format(Locale.ROOT, "Steps add up to %s h, plus %s h (15%%) for the unexpected: %s h in total.", g(subtotal), g(contingency), g(total)));
        if (team > 1) notes.add(String.format(Locale.ROOT, "For %d people, +%d%% coordination time is added, so each person works about %s h.", team, (int) Math.round((overhead - 1) * 100), g(perPerson)));
        notes.add(String.format(Locale.ROOT, "At %d h a week each, that is about %d week%s.", hoursGiven, weeksAtGivenHours, weeksAtGivenHours == 1 ? "" : "s"));
        if (window != null) notes.add(String.format(Locale.ROOT, "The dates give %d week%s. To deliver every planned feature you would need about %d h a week each; the Must work alone needs about %d h.", window, window == 1 ? "" : "s", recommendedHours, mustNeeded));
        if (window != null && !mustFits)
            notes.add(String.format(Locale.ROOT, "Even the Must work needs about %d h a week each, and %d h were given. Raise the hours, lengthen the dates, add people or move a Must item to Should.", mustNeeded, hoursGiven));
        if (window != null && mustNeeded > MAX_SUSTAINED_HOURS_PER_WEEK)
            notes.add("That is more than a person can sustain (" + (int) MAX_SUSTAINED_HOURS_PER_WEEK + " h a week): lengthen the dates, cut features or add people.");
        if (window != null && recommendedHours < hoursGiven) notes.add("The hours asked are more than the work needs for these dates; the plan will finish early rather than stretch the tasks.");
        if (in.requirements().isEmpty()) notes.add("No required skills were given, so no set-up time or technology links could be added.");
        String basis = "Estimate by rule, not measurement: a feature is " + g(FEATURE_HOURS) + " h (up to " + g(FEATURE_HOURS * 2) + " h when it involves integrations, logins, reports and similar); each must-have skill adds set-up time of 3 h at level 3; testing is 35% of the build; "
            + "15% is added for the unexpected. Order and priority follow MoSCoW (DSDM), dependency order, a walking skeleton first (Cockburn) and risk-first spikes (Disciplined Agile). Change any task if it does not fit.";
        return new Blueprint(arch.label, features, chosen.phases(), round2(subtotal), round2(contingency), round2(total), round2(perPerson), recommendedHours, weeks, window, fits, notes, basis);
    }

    private static Phase phase(String key, String name, String goal, List<Step> steps) {
        return new Phase(key, name, goal, steps.stream().mapToDouble(Step::hours).sum(), steps);
    }

    private static double round2(double v) { return Math.round(v * 100) / 100.0; }

    static String g(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v); }
}
