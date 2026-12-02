package com.intelligentallocator.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.catalog.SkillIndexHolder;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.ProblemRequirement;
import com.intelligentallocator.domain.ProblemStatus;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.dto.ProblemDtos.MatchesOut;
import com.intelligentallocator.dto.ProblemDtos.PreviewIn;
import com.intelligentallocator.dto.ProblemDtos.ProblemIn;
import com.intelligentallocator.dto.ProblemDtos.ProblemOut;
import com.intelligentallocator.dto.ProblemDtos.RequirementIn;
import com.intelligentallocator.dto.ProblemDtos.RequirementOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.ProblemRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.MatchingService.RankQuery;
import com.intelligentallocator.service.MatchingService.ResolvedRequirement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Employers post a problem (what needs doing, the tech stack, hours, dates) and immediately get ranked employees. */
@Service
public class ProblemService {
    private final ProblemRepository problems;
    private final AllocationRepository allocations;
    private final UserRepository users;
    private final SkillIndexHolder indexHolder;
    private final MatchingService matching;
    private final AuditService audit;
    private final ObjectMapper mapper;

    public ProblemService(ProblemRepository problems, AllocationRepository allocations, UserRepository users, SkillIndexHolder indexHolder, MatchingService matching,
                          AuditService audit, ObjectMapper mapper) {
        this.problems = problems;
        this.allocations = allocations;
        this.users = users;
        this.indexHolder = indexHolder;
        this.matching = matching;
        this.audit = audit;
        this.mapper = mapper;
    }

    ProblemOut toOut(Problem p, SkillIndex index) {
        Map<AllocationStatus, Long> counts = new HashMap<>();
        for (Object[] r : allocations.countsByStatusForProblem(p.getId())) counts.put((AllocationStatus) r[0], ((Number) r[1]).longValue());
        String company = users.findById(p.getEmployerId()).map(User::getCompany).orElse(null);
        List<RequirementOut> reqs = new ArrayList<>();
        for (ProblemRequirement r : p.getRequirements()) {
            SkillIndex.SkillInfo info = r.getSkillId() == null ? null : index.skills.get(r.getSkillId());
            reqs.add(new RequirementOut(r.getId(), r.getSkillId(), r.getLabel(), info == null ? null : info.kind(), r.getImportance(), r.getMinLevel()));
        }
        return new ProblemOut(p.getId(), p.getTitle(), p.getDescription(), p.getStatus(), p.getTeamSize(), p.getHoursPerWeek(), p.getStartDate(), p.getEndDate(), p.getCreatedAt(),
            company, reqs, counts.getOrDefault(AllocationStatus.PROPOSED, 0L), counts.getOrDefault(AllocationStatus.ACCEPTED, 0L));
    }

    Problem own(AuthUser employer, long id) {
        return problems.findById(id).filter(p -> p.getEmployerId().equals(employer.id())).orElseThrow(() -> ApiException.notFound("Problem not found"));
    }

    private static List<ProblemRequirement> toEntities(List<ResolvedRequirement> resolved) {
        List<ProblemRequirement> out = new ArrayList<>();
        for (ResolvedRequirement r : resolved) {
            ProblemRequirement e = new ProblemRequirement();
            e.setSkillId(r.skillId());
            e.setLabel(r.label());
            e.setImportance(r.importance());
            e.setMinLevel(r.minLevel());
            out.add(e);
        }
        return out;
    }

    @Transactional
    public ProblemOut create(AuthUser employer, ProblemIn in) {
        in.validate();
        SkillIndex index = indexHolder.get();
        Problem p = new Problem();
        p.setEmployerId(employer.id());
        p.setTitle(in.title().trim());
        p.setDescription(in.description().trim());
        p.setTeamSize(in.team());
        p.setHoursPerWeek(in.hours());
        p.setStartDate(in.startDate());
        p.setEndDate(in.endDate());
        p.replaceRequirements(toEntities(matching.resolveRequirements(index, in.reqs())));
        problems.saveAndFlush(p);
        audit.action("problem.created").actor(employer).target("problem", p.getId()).write();
        return toOut(p, index);
    }

    @Transactional(readOnly = true)
    public List<ProblemOut> list(AuthUser employer) {
        SkillIndex index = indexHolder.get();
        return problems.findByEmployerIdOrderByCreatedAtDesc(employer.id()).stream().map(p -> toOut(p, index)).toList();
    }

    @Transactional(readOnly = true)
    public ProblemOut get(AuthUser employer, long id) { return toOut(own(employer, id), indexHolder.get()); }

    @Transactional
    public ProblemOut update(AuthUser employer, long id, PartialBody body) {
        SkillIndex index = indexHolder.get();
        Problem p = own(employer, id);
        String title = body.text("title", 3, 200), description = body.text("description", 10, 20_000);
        Integer team = body.integer("team_size", 1, 200), hours = body.integer("hours_per_week", 1, 80);
        LocalDate start = body.date("start_date"), end = body.date("end_date");
        String statusText = body.text("status", 1, 20);
        ProblemStatus status = null;
        if (statusText != null) {
            try { status = ProblemStatus.valueOf(statusText); } catch (IllegalArgumentException e) { throw ApiException.unprocessable("status: must be OPEN, FILLED or CLOSED"); }
        }
        List<RequirementIn> reqs = null;
        if (body.has("requirements") && !body.isNull("requirements")) {
            if (!body.raw("requirements").isArray() || body.raw("requirements").size() > 60) throw ApiException.unprocessable("requirements: must be a list of at most 60 items");
            try {
                reqs = mapper.convertValue(body.raw("requirements"), new TypeReference<List<RequirementIn>>() {});
            } catch (IllegalArgumentException e) {
                throw ApiException.unprocessable("requirements: invalid");
            }
            reqs.forEach(RequirementIn::validate);
        }
        if (title != null) p.setTitle(title);
        if (description != null) p.setDescription(description);
        if (team != null) p.setTeamSize(team);
        if (hours != null) p.setHoursPerWeek(hours);
        if (body.has("start_date")) p.setStartDate(start);          // may be cleared with null
        if (body.has("end_date")) p.setEndDate(end);
        if (status != null) p.setStatus(status);
        if (p.getStartDate() != null && p.getEndDate() != null && p.getEndDate().isBefore(p.getStartDate())) throw ApiException.unprocessable("End date must not be before the start date");
        if (reqs != null) p.replaceRequirements(toEntities(matching.resolveRequirements(index, reqs)));
        problems.saveAndFlush(p);
        return toOut(p, index);
    }

    @Transactional
    public MessageOut delete(AuthUser employer, long id) {
        Problem p = own(employer, id);
        long holding = allocations.countByProblemIdAndStatusIn(p.getId(), AllocationStatus.OPEN);
        if (holding > 0) throw ApiException.conflict("Cancel this problem's open allocation requests and active allocations before deleting it");
        problems.delete(p);
        audit.action("problem.deleted").actor(employer).target("problem", id).write();
        return new MessageOut("Problem deleted");
    }

    // ----------------------------------------------------------------------------------------------- matching
    /** Ranks employees for a draft problem without saving it, so the employer sees the effect of each tech-stack choice. */
    public MatchesOut preview(AuthUser employer, PreviewIn in) {
        in.asProblem().validate();
        List<ResolvedRequirement> reqs = matching.resolveRequirements(indexHolder.get(), in.asProblem().reqs());
        return matching.rankFor(new RankQuery(null, in.title().trim(), in.description().trim(), reqs, in.asProblem().hours(), in.asProblem().team(), in.startDate(), in.endDate(),
            in.max(), in.unavailableToo()));
    }

    public MatchesOut matches(AuthUser employer, long problemId, int limit, boolean includeUnavailable) {
        RankQuery q = ((java.util.function.Supplier<RankQuery>) () -> {
            Problem p = own(employer, problemId);
            List<ResolvedRequirement> reqs = new ArrayList<>();
            for (ProblemRequirement r : p.getRequirements()) reqs.add(new ResolvedRequirement(r.getSkillId(), r.getLabel(), r.getImportance(), r.getMinLevel()));
            return new RankQuery(p.getId(), p.getTitle(), p.getDescription(), reqs, p.getHoursPerWeek(), p.getTeamSize(), p.getStartDate(), p.getEndDate(), limit, includeUnavailable);
        }).get();
        return matching.rankFor(q);
    }
}
