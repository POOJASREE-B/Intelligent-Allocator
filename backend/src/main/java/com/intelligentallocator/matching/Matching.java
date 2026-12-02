package com.intelligentallocator.matching;

import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.util.TextNorm;
import java.util.ArrayList;
import java.util.List;

/**
 * The evidence side of matching: how well one person's skills cover one problem's requirements. Pure functions - no database, no web.
 *
 * The scoring itself (text similarity, the 15 weighted features, the explanation) lives in the Flask recommender; this class produces the
 * per-requirement facts that service needs and that the employer sees in the "requirements" breakdown:
 * <ul>
 *   <li>exact skill: credit 1.0; related skill: credit {@link #RELATED_CAP} x relatedness (occupation co-usage, see CatalogImporter)</li>
 *   <li>credit is scaled by min(1, person's level / required level)</li>
 *   <li>credit is scaled by confidence: 1.0 when a document corroborates the skill, {@link #DECLARED_CONFIDENCE} when self-declared</li>
 *   <li>MUST requirements weigh 1.0, NICE ones {@link #NICE_WEIGHT}</li>
 * </ul>
 * The constants are design decisions, not fitted values: there is no labelled data in this project that could fit them.
 */
public final class Matching {
    private Matching() {}

    public static final double RELATED_CAP = 0.5;
    public static final double DECLARED_CONFIDENCE = 0.85;
    public static final double NICE_WEIGHT = 0.4;
    public static final double MUST_WEIGHT = 1.0;

    public record Requirement(String label, Long skillId, String importance, int minLevel) {
        public boolean must() { return "MUST".equals(importance); }
    }

    public record CandidateSkill(String label, int level, Long skillId, boolean corroborated) {}

    public record Candidate(long id, List<CandidateSkill> skills, String text) {}

    /** status: matched | below_level | related | missing */
    public record RequirementResult(String label, String importance, int requiredLevel, String status, double credit, String via, Integer level,
                                    boolean corroborated, Double relatedness) {}

    /**
     * Everything measured about one requirement for one candidate, not blended: the recommender decides how much each is worth.
     * {@code exact}/{@code related} carry the level scaling and the trust in self-declared skills; {@code shortfall}, {@code documented} and
     * {@code level} expose the same facts separately.
     */
    public record Signal(double exact, double related, boolean present, double shortfall, boolean documented, int level) {}

    static double levelTerm(int level, int required) { return Math.min(1.0, (double) level / Math.max(1, required)); }

    private static boolean same(Requirement r, CandidateSkill s, String requirementKey) {
        return (r.skillId() != null && r.skillId().equals(s.skillId())) || (r.skillId() == null && TextNorm.compactKey(s.label()).equals(requirementKey));
    }

    public static RequirementResult scoreRequirement(SkillIndex index, Requirement r, Candidate c) {
        double bestExact = -1, bestRelated = -1, bestRelatedness = 0;
        CandidateSkill exactSkill = null, relatedSkill = null;
        String key = TextNorm.compactKey(r.label());
        for (CandidateSkill s : c.skills()) {
            double confidence = s.corroborated() ? 1.0 : DECLARED_CONFIDENCE;
            if (same(r, s, key)) {
                double credit = levelTerm(s.level(), r.minLevel()) * confidence;
                if (exactSkill == null || credit > bestExact) { bestExact = credit; exactSkill = s; }
            } else if (index != null && r.skillId() != null && s.skillId() != null) {
                double relatedness = index.relatedness(s.skillId(), r.skillId());
                if (relatedness > 0) {
                    double credit = RELATED_CAP * relatedness * levelTerm(s.level(), r.minLevel()) * confidence;
                    if (relatedSkill == null || credit > bestRelated) { bestRelated = credit; relatedSkill = s; bestRelatedness = relatedness; }
                }
            }
        }
        if (exactSkill != null && (relatedSkill == null || bestExact >= bestRelated)) {
            return new RequirementResult(r.label(), r.importance(), r.minLevel(), exactSkill.level() >= r.minLevel() ? "matched" : "below_level", round(bestExact, 4),
                exactSkill.label(), exactSkill.level(), exactSkill.corroborated(), null);
        }
        if (relatedSkill != null) {
            return new RequirementResult(r.label(), r.importance(), r.minLevel(), "related", round(bestRelated, 4), relatedSkill.label(), relatedSkill.level(),
                relatedSkill.corroborated(), round(bestRelatedness, 3));
        }
        return new RequirementResult(r.label(), r.importance(), r.minLevel(), "missing", 0.0, null, null, false, null);
    }

    public static Signal signal(SkillIndex index, Requirement r, Candidate c) {
        double exact = 0, related = 0, shortfall = 0;
        boolean present = false, documented = false;
        int level = 0;
        String key = TextNorm.compactKey(r.label());
        for (CandidateSkill s : c.skills()) {
            double confidence = s.corroborated() ? 1.0 : DECLARED_CONFIDENCE;
            double credit = levelTerm(s.level(), r.minLevel()) * confidence;
            if (same(r, s, key)) {
                if (!present || credit > exact) {
                    exact = credit;
                    present = true;
                    shortfall = 1.0 - levelTerm(s.level(), r.minLevel());
                    documented = s.corroborated();
                    level = s.level();
                }
            } else if (index != null && r.skillId() != null && s.skillId() != null) {
                double relatedness = index.relatedness(s.skillId(), r.skillId());
                if (relatedness > 0) related = Math.max(related, relatedness * credit);
            }
        }
        return new Signal(round(exact, 6), round(related, 6), present, round(shortfall, 6), documented, level);
    }

    public static List<Signal> signals(SkillIndex index, List<Requirement> requirements, Candidate c) {
        List<Signal> out = new ArrayList<>(requirements.size());
        for (Requirement r : requirements) out.add(signal(index, r, c));
        return out;
    }

    /** Weighted share of required skills covered (MUST 1.0, NICE 0.4); null when there are no requirements. */
    public static Double skillScore(List<RequirementResult> results) {
        double total = 0, earned = 0;
        for (RequirementResult r : results) {
            double w = "MUST".equals(r.importance()) ? MUST_WEIGHT : NICE_WEIGHT;
            total += w;
            earned += w * r.credit();
        }
        return total == 0 ? null : earned / total;
    }

    public static List<String> missingMust(List<RequirementResult> results) {
        List<String> out = new ArrayList<>();
        for (RequirementResult r : results) if ("MUST".equals(r.importance()) && "missing".equals(r.status())) out.add(r.label());
        return out;
    }

    public static double round(double v, int places) {
        double f = Math.pow(10, places);
        return Math.round(v * f) / f;
    }
}
