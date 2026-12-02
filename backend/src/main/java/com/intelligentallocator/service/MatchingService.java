package com.intelligentallocator.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.catalog.SkillIndexHolder;
import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.Importance;
import com.intelligentallocator.dto.CatalogDtos.ExtractedSkillOut;
import com.intelligentallocator.dto.EmployeeDtos.AvailabilityOut;
import com.intelligentallocator.dto.ProblemDtos.MatchOut;
import com.intelligentallocator.dto.ProblemDtos.MatchesOut;
import com.intelligentallocator.dto.ProblemDtos.ReasonOut;
import com.intelligentallocator.dto.ProblemDtos.RankingModelOut;
import com.intelligentallocator.dto.ProblemDtos.RequirementIn;
import com.intelligentallocator.dto.ProblemDtos.RequirementOut;
import com.intelligentallocator.dto.ProblemDtos.RequirementResultOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.matching.FallbackRanker;
import com.intelligentallocator.matching.Matching;
import com.intelligentallocator.matching.Matching.Candidate;
import com.intelligentallocator.matching.Matching.CandidateSkill;
import com.intelligentallocator.matching.Matching.Requirement;
import com.intelligentallocator.matching.Matching.RequirementResult;
import com.intelligentallocator.matching.RankerClient;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.EmployeeProfileRepository;
import com.intelligentallocator.util.LevelParser;
import com.intelligentallocator.util.TextNorm;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Glue between the database, the evidence functions ({@link Matching}) and the recommender service. For every visible employee it
 * measures how the person's skills meet each requirement, sends those facts plus the texts to the Flask recommender, and presents the
 * answer with the reasons. If the recommender is unreachable the built-in fallback formula ranks instead and the response says so.
 */
@Service
public class MatchingService {
    public record ResolvedRequirement(Long skillId, String label, Importance importance, int minLevel) {}

    public record RankQuery(Long problemId, String title, String description, List<ResolvedRequirement> requirements, int hoursPerWeek, int teamSize,
                            LocalDate startDate, LocalDate endDate, int limit, boolean includeUnavailable) {}

    private final EmployeeProfileRepository profiles;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MatchingService.class);
    private final AllocationRepository allocations;
    private final EmployeeDataService data;
    private final SkillIndexHolder indexHolder;
    private final RankerClient ranker;
    private final RankerModelService learned;

    public MatchingService(EmployeeProfileRepository profiles, AllocationRepository allocations, EmployeeDataService data, SkillIndexHolder indexHolder, RankerClient ranker,
                           RankerModelService learned) {
        this.profiles = profiles;
        this.allocations = allocations;
        this.data = data;
        this.indexHolder = indexHolder;
        this.ranker = ranker;
        this.learned = learned;
    }

    // ----------------------------------------------------------------------------------------------- requirements
    public static int parseMinLevel(Object raw) {
        if (raw == null) return LevelParser.DEFAULT_LEVEL;
        try {
            return LevelParser.parse(raw).level();
        } catch (IllegalArgumentException e) {
            throw ApiException.unprocessable("Required level: " + e.getMessage());
        }
    }

    /** Validates and normalises requirements. Free-text names are linked to the catalogue when they match closely. */
    public List<ResolvedRequirement> resolveRequirements(SkillIndex index, List<RequirementIn> items) {
        List<ResolvedRequirement> out = new ArrayList<>();
        Set<Object> seen = new HashSet<>();
        for (RequirementIn item : items) {
            Long skillId = item.skillId();
            String label = item.label() == null ? "" : TextNorm.clean(item.label()).trim();
            if (skillId != null) {
                SkillIndex.SkillInfo info = index.skills.get(skillId);
                if (info == null) throw ApiException.unprocessable("Unknown skill id " + skillId);
                label = info.label();
            } else {
                SkillIndex.SkillHit hit = index.resolve(label);
                if (hit != null) { skillId = hit.id(); label = hit.label(); }
            }
            Object key = skillId != null ? (Object) skillId : TextNorm.compactKey(label);
            if (!seen.add(key)) continue;
            out.add(new ResolvedRequirement(skillId, label.length() > 255 ? label.substring(0, 255) : label,
                "NICE".equals(item.importance()) ? Importance.NICE : Importance.MUST, parseMinLevel(item.minLevel())));
        }
        return out;
    }

    // ----------------------------------------------------------------------------------------------- ranking
    private static Candidate candidateOf(EmployeeData d) {
        List<CandidateSkill> skills = new ArrayList<>();
        for (EmployeeSkill s : d.skills()) skills.add(new CandidateSkill(s.getLabel(), s.getLevel(), s.getSkillId(), !"DECLARED".equals(d.evidenceOf(s))));
        return new Candidate(d.user().getId(), skills, textOf(d));
    }

    private static String textOf(EmployeeData d) {
        List<String> parts = new ArrayList<>();
        var p = d.profile();
        if (p.getHeadline() != null) parts.add(p.getHeadline());
        if (p.getBio() != null) parts.add(p.getBio());
        if (p.getInterests() != null) parts.add(String.join(" ", p.getInterests()));
        parts.add(d.skills().stream().map(EmployeeSkill::getLabel).reduce((a, b) -> a + " " + b).orElse(""));
        if (!d.sharedText().isEmpty()) parts.add(d.sharedText());
        return String.join("\n", parts);
    }

    public MatchesOut rankFor(RankQuery q) {
        SkillIndex index = indexHolder.get();
        LocalDate windowStart = q.startDate() != null ? q.startDate() : LocalDate.now();
        List<Long> ids = profiles.visibleEmployeeIds();
        Map<Long, EmployeeData> employees = data.load(ids, windowStart, q.endDate(), true, false);

        List<ExtractedSkillOut> suggested = new ArrayList<>();
        List<Requirement> reqs = new ArrayList<>();
        List<Long> requirementIds = new ArrayList<>();
        for (ResolvedRequirement r : q.requirements()) reqs.add(new Requirement(r.label(), r.skillId(), r.importance().name(), r.minLevel()));
        if (reqs.isEmpty()) {
            // No tech stack given: infer one from the problem text so the skill part of the score still works.
            for (SkillIndex.Mention m : index.extract(q.title() + "\n" + q.description(), Set.of("transversal"))) {
                SkillIndex.SkillInfo info = index.skills.get(m.skillId());
                suggested.add(new ExtractedSkillOut(info.id(), info.label(), info.kind(), m.text(), m.count()));
            }
            suggested.sort(Comparator.comparingInt(ExtractedSkillOut::count).reversed().thenComparing(ExtractedSkillOut::label));
            for (ExtractedSkillOut s : suggested.subList(0, Math.min(15, suggested.size()))) reqs.add(new Requirement(s.label(), s.skillId(), "NICE", 3));
        }

        List<EmployeeData> people = new ArrayList<>(employees.values());
        List<Candidate> candidates = people.stream().map(MatchingService::candidateOf).toList();
        String problemText = q.title() + "\n" + q.description() + "\n" + String.join(" ", reqs.stream().map(Requirement::label).toList());

        // per-candidate evidence
        List<List<RequirementResult>> perRequirement = new ArrayList<>();
        List<Double> skillScores = new ArrayList<>();
        for (Candidate c : candidates) {
            List<RequirementResult> results = reqs.stream().map(r -> Matching.scoreRequirement(index, r, c)).toList();
            perRequirement.add(results);
            skillScores.add(Matching.skillScore(results));
        }

        Scores scores = scoreWithRecommender(q, reqs, people, candidates, problemText);
        if (scores == null) scores = fallbackScores(problemText, candidates, skillScores);

        Map<Long, AllocationStatus> existing = new HashMap<>();
        if (q.problemId() != null) {
            for (Allocation a : allocations.findByProblemId(q.problemId())) {
                if (a.getStatus() != AllocationStatus.DECLINED && a.getStatus() != AllocationStatus.CANCELLED) existing.put(a.getEmployeeId(), a.getStatus());
            }
        }

        // order: score desc, id asc
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) order.add(i);
        final Scores sc = scores;
        order.sort(Comparator.<Integer>comparingDouble(i -> -sc.score.get(i)).thenComparingLong(i -> candidates.get(i).id()));

        List<MatchOut> results = new ArrayList<>();
        int eligible = 0;
        for (int i : order) {
            EmployeeData d = people.get(i);
            AvailabilityOut availability = EmployeeDataService.availabilityOf(d.profile(), d.committedHours());
            boolean fits = availability.availableHours() >= q.hoursPerWeek();
            boolean startsLate = d.profile().getAvailableFrom() != null && q.startDate() != null && d.profile().getAvailableFrom().isAfter(q.startDate());
            if (fits) eligible++;
            if (!fits && !q.includeUnavailable()) continue;
            if (results.size() >= q.limit()) continue;
            List<RequirementResult> rr = perRequirement.get(i);
            results.add(new MatchOut(d.user().getId(), d.user().getFullName(), d.profile().getHeadline(), d.profile().getLocation(), d.profile().getYearsExperience(),
                scores.score.get(i), skillScores.get(i) == null ? null : Matching.round(skillScores.get(i), 4), scores.text.get(i),
                rr.stream().map(r -> new RequirementResultOut(r.label(), r.importance(), r.requiredLevel(), r.status(), r.credit(), r.via(), r.level(), r.corroborated(), r.relatedness())).toList(),
                Matching.missingMust(rr), EmployeeDataService.topSkills(d, 6), availability, fits, startsLate, existing.get(d.user().getId()), scores.features.get(i), scores.reasons.get(i)));
        }
        List<RequirementOut> used = new ArrayList<>();
        for (int i = 0; i < reqs.size(); i++) {
            Requirement r = reqs.get(i);
            SkillIndex.SkillInfo info = r.skillId() == null ? null : index.skills.get(r.skillId());
            used.add(new RequirementOut(i + 1, r.skillId(), r.label(), info == null ? null : info.kind(), Importance.valueOf(r.importance()), r.minLevel()));
        }
        return new MatchesOut(scores.model, q.problemId(), candidates.size(), eligible, used, suggested.subList(0, Math.min(15, suggested.size())), results);
    }

    private static final class Scores {
        RankingModelOut model;
        List<Double> score = new ArrayList<>(), text = new ArrayList<>();
        List<Map<String, Double>> features = new ArrayList<>();
        List<List<ReasonOut>> reasons = new ArrayList<>();
    }

    private Scores scoreWithRecommender(RankQuery q, List<Requirement> reqs, List<EmployeeData> people, List<Candidate> candidates, String problemText) {
        if (candidates.isEmpty()) return emptyScores(null);
        SkillIndex index = indexHolder.get();
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("title", q.title());
        problem.put("text", problemText);
        problem.put("hours_per_week", q.hoursPerWeek());
        problem.put("team_size", q.teamSize());
        problem.put("start_date", q.startDate() == null ? null : q.startDate().toString());
        problem.put("end_date", q.endDate() == null ? null : q.endDate().toString());
        List<Map<String, Object>> requirementList = new ArrayList<>();
        for (Requirement r : reqs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", r.label()); m.put("skill_id", r.skillId()); m.put("importance", r.importance()); m.put("min_level", r.minLevel());
            requirementList.add(m);
        }
        problem.put("requirements", requirementList);
        List<Map<String, Object>> people2 = new ArrayList<>();
        for (int i = 0; i < candidates.size(); i++) {
            EmployeeData d = people.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", candidates.get(i).id());
            m.put("text", candidates.get(i).text());
            m.put("headline", d.profile().getHeadline());
            m.put("years_experience", d.profile().getYearsExperience());
            m.put("weekly_capacity_hours", d.profile().getWeeklyCapacityHours());
            m.put("committed_hours", d.committedHours());
            m.put("available_from", d.profile().getAvailableFrom() == null ? null : d.profile().getAvailableFrom().toString());
            m.put("skill_count", d.skills().size());
            m.put("documented_skill_count", d.skills().stream().filter(s -> !"DECLARED".equals(d.evidenceOf(s))).count());
            List<Map<String, Object>> sig = new ArrayList<>();
            for (Matching.Signal s : Matching.signals(index, reqs, candidates.get(i))) {
                Map<String, Object> sm = new LinkedHashMap<>();
                sm.put("exact", s.exact()); sm.put("related", s.related()); sm.put("present", s.present()); sm.put("shortfall", s.shortfall());
                sm.put("documented", s.documented()); sm.put("level", s.level());
                sig.add(sm);
            }
            m.put("signals", sig);
            people2.add(m);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("problem", problem);
        payload.put("candidates", people2);
        Map<String, Object> adopted = learned.modelForRanking();               // null until a learned model has passed its validation gates
        if (adopted != null) payload.put("model", adopted);
        JsonNode answer = ranker.rank(payload);
        if (answer == null) return null;
        try {
            Map<Long, JsonNode> byId = new HashMap<>();
            for (JsonNode r : answer.get("results")) byId.put(r.get("id").asLong(), r);
            Scores out = emptyScores(answer.path("model"));
            for (Candidate c : candidates) {
                JsonNode r = byId.get(c.id());
                if (r == null) return null;                          // an incomplete answer is not trusted
                out.score.add(r.get("score").asDouble());
                out.text.add(r.path("text_score").asDouble(0.0));
                Map<String, Double> f = new LinkedHashMap<>();
                r.path("features").fields().forEachRemaining(e -> f.put(e.getKey(), e.getValue().asDouble()));
                out.features.add(f);
                List<ReasonOut> reasons = new ArrayList<>();
                for (JsonNode x : r.path("reasons")) {
                    reasons.add(new ReasonOut(x.path("feature").asText(), x.path("label").asText(), x.path("value").asDouble(),
                        x.hasNonNull("typical") ? x.get("typical").asDouble() : null, x.path("contribution").asDouble()));
                }
                out.reasons.add(reasons);
            }
            return out;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Scores emptyScores(JsonNode model) {
        Scores s = new Scores();
        if (model == null || model.isMissingNode() || model.isNull()) {
            s.model = fallbackModel();
        } else {
            Map<String, Double> weights = new LinkedHashMap<>();
            model.path("weights").fields().forEachRemaining(e -> weights.put(e.getKey(), e.getValue().asDouble()));
            s.model = new RankingModelOut(model.path("kind").asText("formula"), model.path("source").asText(null), 0, model.path("detail").asText(null), weights, null);
        }
        return s;
    }

    static RankingModelOut fallbackModel() {
        return new RankingModelOut("formula", "built-in fallback", 0,
            "The recommender service could not be reached, so the built-in fallback formula ranked this list: 0.2 x skill coverage + 0.8 x text similarity.",
            Map.of("skill_coverage", FallbackRanker.W_SKILL, "text_similarity", FallbackRanker.W_TEXT), null);
    }

    private Scores fallbackScores(String problemText, List<Candidate> candidates, List<Double> skillScores) {
        Scores s = new Scores();
        s.model = fallbackModel();
        List<Double> raw = FallbackRanker.textScores(problemText, candidates.stream().map(Candidate::text).toList());
        double top = raw.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
        for (int i = 0; i < candidates.size(); i++) {
            double text = top > 0 ? raw.get(i) / top : 0.0;
            Double skill = skillScores.get(i);
            double fin = skill == null ? text : FallbackRanker.W_SKILL * skill + FallbackRanker.W_TEXT * text;
            s.score.add(Matching.round(fin, 4));
            s.text.add(Matching.round(text, 4));
            Map<String, Double> f = new LinkedHashMap<>();
            f.put("text_norm", Matching.round(text, 4));
            if (skill != null) f.put("skill_coverage", Matching.round(skill, 4));
            s.features.add(f);
            List<ReasonOut> reasons = new ArrayList<>();
            if (skill != null) reasons.add(new ReasonOut("skills", "Skill coverage (fixed formula)", Matching.round(skill, 4), null, Matching.round(FallbackRanker.W_SKILL * skill, 4)));
            reasons.add(new ReasonOut("text_norm", "Problem text vs. profile and documents (relative to the best match)", Matching.round(text, 4), null,
                Matching.round((skill == null ? 1.0 : FallbackRanker.W_TEXT) * text, 4)));
            s.reasons.add(reasons);
        }
        return s;
    }

    // ----------------------------------------------------------------------------------------------- model card
    /** The card shown on "How ranking works": the recommender's own card, or a short note when it cannot be reached. */
    public Map<String, Object> modelCard() {
        JsonNode card = ranker.modelCard();
        Map<String, Object> out = new LinkedHashMap<>();
        if (card != null) {
            card.fields().forEachRemaining(e -> out.put(e.getKey(), e.getValue()));
        } else {
            RankingModelOut f = fallbackModel();
            out.put("kind", f.kind());
            out.put("detail", f.detail());
            out.put("selection_rule", "The recommender service is not reachable right now; this is the built-in fallback formula.");
            out.put("feature_labels", Map.of("skill_coverage", "Skill coverage (fixed formula)", "text_similarity", "Problem text vs. profile and documents"));
            out.put("caveats", List.of("The recommender service did not answer. Start it (docker compose up recommender) to get the full 15-feature explanation."));
        }
        addLearning(out);
        return out;
    }

    /** Adds what the learned layer has done: waiting for outcomes, tested and not adopted, or adopted (then it is also what ranks people). */
    private void addLearning(Map<String, Object> out) {
        try {
            Map<String, Object> status = learned.learningStatus();
            out.put("learning", status);
            Map<String, Object> features = learned.adoptedFeatures();
            if (features != null && "adopted".equals(status.get("status"))) {
                out.put("prior_kind", out.get("kind"));
                out.put("kind", "learned");
                out.put("source", "allocation outcomes");
                out.put("outcomes_used", status.get("outcomes_used"));
                out.put("features", features);
                out.put("selection_rule", "A learned model replaces the design priors only when, on held-out folds, it beats the base accept rate (one-sided 1% test) and is not "
                    + "significantly worse than the priors (one-sided 5% test). Otherwise the priors stay in charge.");
                Object caveats = out.get("caveats");
                List<Object> merged = new java.util.ArrayList<>();
                merged.add("The learned score is the estimated chance that a person ACCEPTS a request. Employees also decline for reasons unrelated to fit, and only people an "
                    + "employer chose to ask are ever observed, so the model learns who tends to accept among those already asked, not who would be best.");
                if (caveats instanceof JsonNode node && node.isArray()) node.forEach(merged::add);
                out.put("caveats", merged);
            }
        } catch (RuntimeException e) {
            log.warn("could not add the learning status to the model card", e);
        }
    }
}
