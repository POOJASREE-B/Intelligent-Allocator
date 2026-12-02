package com.intelligentallocator.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationPlan;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.PlanStatus;
import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.ProblemStatus;
import com.intelligentallocator.domain.Role;
import com.intelligentallocator.domain.TaskStatus;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.dto.ProblemDtos.AllocationCreate;
import com.intelligentallocator.dto.ProblemDtos.AllocationOut;
import com.intelligentallocator.dto.ProblemDtos.EmployerSummaryOut;
import com.intelligentallocator.dto.ProblemDtos.MatchOut;
import com.intelligentallocator.dto.ProblemDtos.MatchesOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationPlanRepository;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.EmployeeProfileRepository;
import com.intelligentallocator.repository.PlanTaskRepository;
import com.intelligentallocator.repository.ProblemRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.MatchingService.RankQuery;
import com.intelligentallocator.service.MatchingService.ResolvedRequirement;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The allocation workflow: an employer asks an employee to join a problem (PROPOSED), the employee accepts or declines, the employer can
 * cancel or complete.
 *
 * <b>Capacity rule (no double-booking).</b> Only ACCEPTED allocations hold weekly hours: sending a request changes nothing about the employee's
 * availability. A request is still refused up front when the hours are not free right now, and the hours are committed - and checked again, because
 * other projects may have been accepted since - when the employee accepts. Both checks run under a row lock on the employee's profile, so two
 * answers or two requests for the same person are serialised, and the transaction runs at READ COMMITTED so the check sees everything committed
 * before the lock was granted. Accepting also drafts the plan (see {@link #respond}).
 *
 * <b>Lock order, everywhere:</b> employee profile, then problem, then allocation. A fixed order is what prevents deadlocks between the
 * employer actions and the employee's answer.
 *
 * <b>Known limit:</b> hours are summed over every allocation that overlaps the new period, not as a day-by-day maximum. Two earlier
 * allocations that overlap the new one but not each other are therefore counted together; the rule errs on the side of refusing.
 */
@Service
public class AllocationService {
    @PersistenceContext
    private EntityManager em;

    private final AllocationRepository allocations;
    private final ProblemRepository problems;
    private final EmployeeProfileRepository profiles;
    private final UserRepository users;
    private final AllocationPlanRepository plans;
    private final PlanHistory history;
    private final BlueprintService blueprints;
    private final PlanTaskRepository planTasks;
    private final EmployeeDataService data;
    private final MatchingService matching;
    private final NotificationService notifications;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final RankerModelService rankerModels;
    private final java.time.Clock clock;

    public AllocationService(AllocationRepository allocations, ProblemRepository problems, EmployeeProfileRepository profiles, UserRepository users, AllocationPlanRepository plans,
                             PlanTaskRepository planTasks, EmployeeDataService data, MatchingService matching, NotificationService notifications, AuditService audit,
                             TransactionTemplate tx, ObjectMapper mapper, RankerModelService rankerModels, PlanHistory history, BlueprintService blueprints, java.time.Clock clock) {
        this.allocations = allocations;
        this.problems = problems;
        this.profiles = profiles;
        this.users = users;
        this.plans = plans;
        this.planTasks = planTasks;
        this.data = data;
        this.matching = matching;
        this.notifications = notifications;
        this.audit = audit;
        this.tx = tx;
        this.mapper = mapper;
        this.rankerModels = rankerModels;
        this.history = history;
        this.blueprints = blueprints;
        this.clock = clock;
    }

    private static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC); }

    // ----------------------------------------------------------------------------------------------- mapping
    /** Works for rows read from the database and for rows created in this transaction (whose associations are not loaded yet). */
    AllocationOut toOut(Allocation a, boolean withDescription) {
        Problem p = a.getProblem() != null ? a.getProblem() : problems.findById(a.getProblemId()).orElseThrow();
        User employee = a.getEmployee() != null ? a.getEmployee() : users.findById(a.getEmployeeId()).orElseThrow();
        User employer = p.getEmployer() != null ? p.getEmployer() : users.findById(p.getEmployerId()).orElseThrow();
        return new AllocationOut(a.getId(), a.getProblemId(), p.getTitle(), withDescription ? p.getDescription() : null, employer.getCompany(), a.getEmployeeId(), employee.getFullName(),
            a.getHoursPerWeek(), a.getStartDate(), a.getEndDate(), a.getStatus(), a.getMatchScore(), a.getExplanation(), a.getCreatedAt(), a.getRespondedAt());
    }

    /** Re-reads the row under a write lock, so the state seen afterwards is the latest committed one even if it was cached in this transaction. */
    private <T> T lockFresh(Class<T> type, Object id) {
        T entity = em.find(type, id);
        if (entity != null) em.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        return entity;
    }

    private Problem ownProblemOrThrow(AuthUser employer, Problem p) {
        if (p == null || !p.getEmployerId().equals(employer.id())) throw ApiException.notFound("Problem not found");
        return p;
    }

    // ----------------------------------------------------------------------------------------------- employer: ask someone to join
    private record Params(int hours, LocalDate start, LocalDate end) {}

    private Params paramsOf(Problem problem, AllocationCreate in) {
        int hours = in.hoursPerWeek() != null ? in.hoursPerWeek() : problem.getHoursPerWeek();
        LocalDate start = in.startDate() != null ? in.startDate() : problem.getStartDate() != null ? problem.getStartDate() : LocalDate.now();
        LocalDate end = in.endDate() != null ? in.endDate() : problem.getEndDate();
        if (end != null && end.isBefore(start)) throw ApiException.unprocessable("End date must not be before the start date");
        if (start.getYear() < 2000 || start.getYear() > 2100 || (end != null && (end.getYear() > 2100 || java.time.temporal.ChronoUnit.DAYS.between(start, end) > 5 * 366)))
            throw ApiException.unprocessable("The dates must be between the years 2000 and 2100 and last at most five years");
        return new Params(hours, start, end);
    }

    public AllocationOut create(AuthUser employer, long problemId, AllocationCreate in) {
        in.validate();
        // 1. cheap checks and the inputs of the ranking snapshot (short read-only transaction, no locks)
        RankQuery query = tx.execute(s -> {
            Problem problem = ownProblemOrThrow(employer, problems.findById(problemId).orElse(null));
            if (problem.getStatus() == ProblemStatus.CLOSED) throw ApiException.conflict("This problem is closed");
            Params prm = paramsOf(problem, in);
            List<ResolvedRequirement> reqs = new ArrayList<>();
            problem.getRequirements().forEach(r -> reqs.add(new ResolvedRequirement(r.getSkillId(), r.getLabel(), r.getImportance(), r.getMinLevel())));
            return new RankQuery(problem.getId(), problem.getTitle(), problem.getDescription(), reqs, prm.hours(), problem.getTeamSize(), prm.start(), prm.end(), 100, true);
        });
        // 2. snapshot of why this person was suggested (kept even if their profile changes later). Done outside any transaction or lock:
        //    it may call the recommender over HTTP and must not hold a database lock while it waits.
        MatchesOut ranking = matching.rankFor(query);
        MatchOut mine = ranking.results().stream().filter(m -> m.employeeId() == in.employeeId()).findFirst().orElse(null);
        Map<String, Object> explanation = null;
        if (mine != null) {
            explanation = new LinkedHashMap<>();
            explanation.put("skill_score", mine.skillScore());
            explanation.put("text_score", mine.textScore());
            explanation.put("features", mine.features());
            explanation.put("ranking_model", ranking.rankingModel() == null ? "formula" : ranking.rankingModel().kind());
            explanation.put("requirements", mapper.convertValue(mine.requirements(), new TypeReference<List<Map<String, Object>>>() {}));
            explanation.put("generated_at", now().toString());
        }
        Map<String, Object> snapshot = explanation;
        Double score = mine == null ? null : mine.score();

        // 3. the decision: lock, check capacity, insert - one transaction
        Allocation saved = tx.execute(s -> {
            EmployeeProfile profile = lockFresh(EmployeeProfile.class, in.employeeId());          // lock 1: employee
            if (profile == null || !profile.isOpenToWork()) throw ApiException.notFound("Employee not found");
            User person = users.findById(in.employeeId()).orElse(null);
            if (person == null || !person.isActive() || person.getRole() != Role.EMPLOYEE) throw ApiException.notFound("Employee not found");
            Problem problem = ownProblemOrThrow(employer, lockFresh(Problem.class, problemId));       // lock 2: problem
            if (problem.getStatus() == ProblemStatus.CLOSED) throw ApiException.conflict("This problem is closed");
            Params prm = paramsOf(problem, in);
            if (allocations.existsByProblemIdAndEmployeeIdAndStatusIn(problem.getId(), in.employeeId(),
                List.of(AllocationStatus.PROPOSED, AllocationStatus.ACCEPTED, AllocationStatus.COMPLETED))) {
                throw ApiException.conflict("This employee already has an open request or allocation for this problem");
            }
            double committed = data.committedHours(List.of(in.employeeId()), prm.start(), prm.end()).getOrDefault(in.employeeId(), 0.0);
            double free = profile.getWeeklyCapacityHours() - committed;
            if (prm.hours() > free) {
                throw ApiException.conflict(String.format("Not enough free capacity: %s h/week available in that period, %d h/week requested", num(Math.max(0, free)), prm.hours()));
            }
            if (profile.getAvailableFrom() != null && profile.getAvailableFrom().isAfter(prm.start())) {
                throw ApiException.conflict("This employee is available from " + profile.getAvailableFrom());
            }
            Allocation a = new Allocation();
            a.setProblemId(problem.getId());
            a.setEmployeeId(in.employeeId());
            a.setHoursPerWeek(prm.hours());
            a.setStartDate(prm.start());
            a.setEndDate(prm.end());
            a.setStatus(AllocationStatus.PROPOSED);
            a.setMatchScore(score);
            a.setExplanation(snapshot);
            allocations.saveAndFlush(a);
            String company = employer.company() == null || employer.company().isBlank() ? "An employer" : employer.company();
            notifications.notify(in.employeeId(), "allocation.proposed", company + " asked you to join a project", problem.getTitle(), "/requests");
            return a;
        });
        audit.action("allocation.proposed").actor(employer).target("allocation", saved.getId()).detail("problem_id", problemId).detail("employee_id", in.employeeId()).write();
        return tx.execute(s -> toOut(saved, false));
    }

    private static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    // ----------------------------------------------------------------------------------------------- employer: read
    public List<AllocationOut> ofProblem(AuthUser employer, long problemId) {
        return tx.execute(s -> {
            ownProblemOrThrow(employer, problems.findById(problemId).orElse(null));
            return allocations.findByProblemIdOrderByCreatedAtDesc(problemId).stream().map(a -> toOut(a, false)).toList();
        });
    }

    public List<AllocationOut> ofEmployer(AuthUser employer) {
        return tx.execute(s -> allocations.findAllOfEmployer(employer.id()).stream().map(a -> toOut(a, false)).toList());
    }

    private Allocation ownAllocation(AuthUser employer, long id) {
        Allocation a = allocations.findById(id).orElseThrow(() -> ApiException.notFound("Allocation not found"));
        Problem p = problems.findById(a.getProblemId()).orElseThrow(() -> ApiException.notFound("Allocation not found"));
        if (!p.getEmployerId().equals(employer.id())) throw ApiException.notFound("Allocation not found");
        return a;
    }

    /** Takes the three locks in the fixed order and returns the allocation as it is now. */
    private Allocation lockChain(Allocation seen) {
        lockFresh(EmployeeProfile.class, seen.getEmployeeId());
        lockFresh(Problem.class, seen.getProblemId());
        return lockFresh(Allocation.class, seen.getId());
    }

    public AllocationOut cancel(AuthUser employer, long id) {
        Allocation saved = tx.execute(s -> {
            Allocation a = lockChain(ownAllocation(employer, id));
            if (!AllocationStatus.OPEN.contains(a.getStatus())) throw ApiException.conflict("A " + a.getStatus().name().toLowerCase() + " allocation cannot be cancelled");
            a.setStatus(AllocationStatus.CANCELLED);
            a.setRespondedAt(now());
            closePlan(a.getId(), PlanStatus.CANCELLED, "cancelled", employer.id(), "The employer cancelled the allocation");
            Problem p = em.find(Problem.class, a.getProblemId());
            if (p.getStatus() == ProblemStatus.FILLED) {
                long accepted = allocations.countByProblemIdAndStatusAndIdNot(p.getId(), AllocationStatus.ACCEPTED, a.getId());
                if (accepted < p.getTeamSize()) p.setStatus(ProblemStatus.OPEN);
            }
            notifications.notify(a.getEmployeeId(), "allocation.cancelled", "A project request was cancelled", p.getTitle(), "/requests");
            allocations.saveAndFlush(a);
            return a;
        });
        audit.action("allocation.cancelled").actor(employer).target("allocation", id).write();
        return tx.execute(s -> toOut(saved, false));
    }

    /**
     * Ends the assignment and frees the employee: a completed allocation no longer holds weekly hours, so the person is bookable again from this
     * moment. Work still open in an approved plan blocks it unless the employer confirms with force=true (nothing is deleted either way).
     */
    public AllocationOut complete(AuthUser employer, long id, boolean force) {
        long[] open = new long[1], optional = new long[1];
        Allocation saved = tx.execute(s -> {
            Allocation a = lockChain(ownAllocation(employer, id));
            if (a.getStatus() != AllocationStatus.ACCEPTED) throw ApiException.conflict("Only an accepted allocation can be completed");
            AllocationPlan plan = plans.findById(a.getId()).orElse(null);
            boolean seen = plan != null && (plan.getStatus() != PlanStatus.DRAFT || plan.getApprovedAt() != null);      // a draft the employer never saw is not "planned work"
            java.util.List<com.intelligentallocator.domain.PlanTask> todo = seen ? planTasks.findOfAllocation(a.getId()).stream().filter(t -> t.getStatus() == TaskStatus.TODO && !t.isExtra()).toList() : java.util.List.of();
            open[0] = todo.stream().filter(t -> !PlanRules.isOptional(t)).count();            // open Should/Could tasks do not block completion: they are reported, not forced
            optional[0] = todo.stream().filter(PlanRules::isOptional).count();
            if (open[0] > 0 && !force) {
                throw ApiException.conflict(open[0] + " planned task" + (open[0] > 1 ? "s are" : " is") + " not checked off yet. Review the plan first, or confirm that the project is finished anyway.");
            }
            a.setStatus(AllocationStatus.COMPLETED);
            if (a.getRespondedAt() == null) a.setRespondedAt(now());
            closePlan(a.getId(), PlanStatus.COMPLETED, "completed", employer.id(),
                (open[0] > 0 ? "Completed by the employer with " + open[0] + " planned task" + (open[0] > 1 ? "s" : "") + " still open" : "Completed by the employer; every required task was checked off")
                    + (optional[0] > 0 ? "; " + optional[0] + " optional (Should/Could) task" + (optional[0] > 1 ? "s were" : " was") + " left for next time" : ""));
            Problem p = em.find(Problem.class, a.getProblemId());
            notifications.notify(a.getEmployeeId(), "allocation.completed", "Project completed: your hours are free again",
                p.getTitle() + ": " + a.getHoursPerWeek() + " h a week are available for new work.", "/plans/" + a.getId());
            allocations.saveAndFlush(a);
            return a;
        });
        audit.action("allocation.completed").actor(employer).target("allocation", id).detail("open_tasks", open[0]).detail("forced", open[0] > 0).write();
        return tx.execute(s -> toOut(saved, false));
    }

    // ----------------------------------------------------------------------------------------------- employee
    public List<AllocationOut> mine(AuthUser me) {
        return tx.execute(s -> allocations.findByEmployeeIdOrderByCreatedAtDesc(me.id()).stream().map(a -> toOut(a, true)).toList());
    }

    public AllocationOut respond(AuthUser me, long id, boolean accept) {
        Allocation saved = tx.execute(s -> {
            lockFresh(EmployeeProfile.class, me.id());                                   // lock 1: this employee, so two answers cannot both pass the checks
            Allocation seen = allocations.findById(id).orElse(null);
            if (seen == null || !seen.getEmployeeId().equals(me.id())) throw ApiException.notFound("Allocation not found");
            Problem problem = lockFresh(Problem.class, seen.getProblemId());              // lock 2: people answering for one problem are serialised, so the team count is never read stale
            Allocation a = lockFresh(Allocation.class, id);
            if (a.getStatus() != AllocationStatus.PROPOSED) throw ApiException.conflict("This request is already " + a.getStatus().name().toLowerCase());
            if (accept) {
                long accepted = allocations.countByProblemIdAndStatus(problem.getId(), AllocationStatus.ACCEPTED);
                if (accepted >= problem.getTeamSize()) throw ApiException.conflict("The team for this problem is already full");
                // Hours are committed only now, so this is where over-booking is caught (under the employee lock taken above): requests sent earlier
                // reserved nothing, so another project may have been accepted since.
                EmployeeProfile mine = em.find(EmployeeProfile.class, me.id());
                double committed = data.committedHours(List.of(me.id()), a.getStartDate(), a.getEndDate(), a.getId()).getOrDefault(me.id(), 0.0);
                if (mine == null || committed + a.getHoursPerWeek() > mine.getWeeklyCapacityHours()) {
                    double free = Math.max(0.0, (mine == null ? 0 : mine.getWeeklyCapacityHours()) - committed);
                    throw ApiException.conflict("You no longer have enough free hours for this: " + num(free) + " h/week free in that period, " + a.getHoursPerWeek() + " h/week requested.");
                }
                a.setStatus(AllocationStatus.ACCEPTED);
                if (accepted + 1 >= problem.getTeamSize() && problem.getStatus() == ProblemStatus.OPEN) problem.setStatus(ProblemStatus.FILLED);
            } else {
                a.setStatus(AllocationStatus.DECLINED);
            }
            a.setRespondedAt(now());
            if (accept) createAutoPlan(a, problem);
            String who = me.fullName() == null ? "An employee" : me.fullName();
            notifications.notify(problem.getEmployerId(), accept ? "allocation.accepted" : "allocation.declined", who + (accept ? " accepted" : " declined") + " your request",
                problem.getTitle(), accept ? "/plans" : "/allocations");
            allocations.saveAndFlush(a);
            return a;
        });
        audit.action(accept ? "allocation.accepted" : "allocation.declined").actor(me).target("allocation", id).write();
        rankerModels.maybeRetrainAsync();                  // a new decision is a new training example; retrains in the background once enough have piled up
        return tx.execute(s -> toOut(saved, true));
    }

    /** Closes the plan of an allocation that ended: it becomes read-only history, and the step is written to the plan's trail. A plan that never existed is not invented. */
    private void closePlan(long allocationId, PlanStatus to, String event, long actorId, String note) {
        AllocationPlan plan = plans.findById(allocationId).orElse(null);
        if (plan == null) return;
        PlanStatus from = plan.getStatus();
        plan.setStatus(to);
        plan.setClosedAt(now());
        plans.saveAndFlush(plan);
        history.record(allocationId, event, from, to, actorId, "EMPLOYER", note, plan.getRevision());
    }

    /**
     * Accepting produces a ready, realistic plan at once: deadlines come from the hours and dates actually agreed (see PlanRules.generatePlan). It is
     * recorded as approved, because the employer asked for exactly this work, and the employer can change any task afterwards.
     */
    private void createAutoPlan(Allocation a, Problem problem) {
        List<PlanRules.PlanStep> steps = BlueprintService.planSteps(blueprints.of(problem));
        List<PlanRules.Drafted> rows = PlanRules.generatePlan(a, steps, LocalDate.now(clock));
        for (PlanRules.Drafted d : rows) {
            com.intelligentallocator.domain.PlanTask t = new com.intelligentallocator.domain.PlanTask();
            t.setAllocationId(a.getId());
            t.setTitle(d.title());
            t.setDescription(d.description());
            t.setPlannedDate(d.plannedDate());
            t.setEstimatedMinutes(d.estimatedMinutes());
            t.setOrigin("AUTO");
            t.setPhase(d.phase());
            t.setPriority(d.priority());
            t.setSources(com.intelligentallocator.blueprint.SourceJson.write(d.sources()));
            planTasks.save(t);
        }
        planTasks.flush();
        AllocationPlan plan = new AllocationPlan();
        plan.setAllocationId(a.getId());
        plan.setStatus(PlanStatus.APPROVED);
        plan.setRevision(1);
        plan.setApprovedAt(now());
        plan.setAutoGenerated(true);
        plan.setApprovedDigest(PlanRules.digest(planTasks.findOfAllocation(a.getId())));
        plans.saveAndFlush(plan);
        history.record(a.getId(), "auto_generated", null, PlanStatus.APPROVED, a.getEmployeeId(), "EMPLOYEE",
            "Drafted on accept: " + rows.size() + " tasks within " + a.getHoursPerWeek() + " h a week", plan.getRevision());
    }

    // ----------------------------------------------------------------------------------------------- employer dashboard numbers
    public EmployerSummaryOut employerSummary(AuthUser employer) {
        return tx.execute(s -> {
            LocalDate today = LocalDate.now();
            long openProblems = problems.countByEmployerIdAndStatus(employer.id(), ProblemStatus.OPEN);
            Map<AllocationStatus, Long> counts = new java.util.HashMap<>();
            for (Object[] r : allocations.countsByStatusForEmployer(employer.id())) counts.put((AllocationStatus) r[0], ((Number) r[1]).longValue());
            List<Long> ids = profiles.visibleEmployeeIds();
            Map<Long, Double> committed = data.committedHours(ids, today, today);
            long available = 0;
            for (EmployeeProfile p : profiles.findAllById(ids)) if (p.getWeeklyCapacityHours() - committed.getOrDefault(p.getUserId(), 0.0) > 0) available++;
            return new EmployerSummaryOut(openProblems, ids.size(), available, counts.getOrDefault(AllocationStatus.PROPOSED, 0L), counts.getOrDefault(AllocationStatus.ACCEPTED, 0L),
                counts.getOrDefault(AllocationStatus.COMPLETED, 0L));
        });
    }
}
