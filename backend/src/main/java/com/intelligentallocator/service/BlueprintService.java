package com.intelligentallocator.service;

import com.intelligentallocator.blueprint.Blueprint;
import com.intelligentallocator.blueprint.ProjectBlueprint;
import com.intelligentallocator.blueprint.ProjectBlueprint.Req;
import com.intelligentallocator.blueprint.SourceLibrary;
import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.catalog.SkillIndexHolder;
import com.intelligentallocator.domain.Importance;
import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.ProblemRequirement;
import com.intelligentallocator.dto.ProblemDtos.ProblemIn;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.PlanRules.PlanStep;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The project blueprint for a problem: the step-by-step way of doing it, the hours it needs and the recommended weekly hours. It is computed on demand
 * from the brief (see {@link ProjectBlueprint}), never stored, so it always matches the problem as it is now.
 */
@Service
public class BlueprintService {
    private final SourceLibrary sources;
    private final ProblemService problems;
    private final MatchingService matching;
    private final SkillIndexHolder indexHolder;

    public BlueprintService(SourceLibrary sources, ProblemService problems, MatchingService matching, SkillIndexHolder indexHolder) {
        this.sources = sources;
        this.problems = problems;
        this.matching = matching;
        this.indexHolder = indexHolder;
    }

    /** From a stored problem. */
    public Blueprint of(Problem p) {
        List<Req> reqs = new ArrayList<>();
        for (ProblemRequirement r : p.getRequirements()) reqs.add(new Req(r.getLabel(), r.getImportance() == Importance.MUST, r.getMinLevel()));
        return build(p.getTitle(), p.getDescription(), reqs, p.getTeamSize(), p.getHoursPerWeek(), p.getStartDate(), p.getEndDate());
    }

    /** While the employer is still writing the problem: nothing is saved. */
    public Blueprint preview(ProblemIn in) {
        in.validate();
        List<Req> reqs = new ArrayList<>();
        for (var r : matching.resolveRequirements(indexHolder.get(), in.reqs())) reqs.add(new Req(r.label(), r.importance() == Importance.MUST, r.minLevel()));
        return build(in.title(), in.description(), reqs, in.team(), in.hours(), in.startDate(), in.endDate());
    }

    @Transactional(readOnly = true)
    public Blueprint forEmployer(AuthUser employer, long problemId) { return of(problems.own(employer, problemId)); }

    private Blueprint build(String title, String description, List<Req> reqs, int team, int hours, LocalDate start, LocalDate end) {
        List<Req> use = reqs;
        if (use.isEmpty()) {                       // no skills given: the skills named in the brief are taken as must-haves, at the middle level
            use = new ArrayList<>();
            SkillIndex index = indexHolder.get();
            for (SkillIndex.Mention m : index.extractFromDocument(title + "\n" + description).stream().limit(6).toList()) {
                SkillIndex.SkillInfo info = index.skills.get(m.skillId());
                if (info != null) use.add(new Req(info.label(), true, 3));
            }
        }
        return ProjectBlueprint.generate(new ProjectBlueprint.Input(title, description, use, team, hours, start, end), sources);
    }

    /** The blueprint's steps as one person works through them: each step's hours already include the coordination time and the 15% for the unexpected. */
    public static List<PlanStep> planSteps(Blueprint b) {
        double factor = b.subtotalHours() <= 0 ? 1 : b.hoursPerPerson() / b.subtotalHours();
        List<PlanStep> out = new ArrayList<>();
        for (Blueprint.Step s : b.steps()) {
            out.add(new PlanStep(s.title(), s.description() + "\n\nDone when: " + s.doneWhen(), s.phase(), s.hours() * factor, s.priority(), s.sources()));
        }
        return out;
    }
}
