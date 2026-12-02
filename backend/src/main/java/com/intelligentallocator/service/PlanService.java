package com.intelligentallocator.service;

import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationPlan;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.EmployeeProfile;
import com.intelligentallocator.domain.PlanStatus;
import com.intelligentallocator.domain.PlanTask;
import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.TaskComment;
import com.intelligentallocator.domain.TaskStatus;
import com.intelligentallocator.domain.User;
import com.intelligentallocator.domain.WeeklyGoal;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.dto.PlanDtos.CheckInIn;
import com.intelligentallocator.dto.PlanDtos.CommentIn;
import com.intelligentallocator.dto.PlanDtos.CommentOut;
import com.intelligentallocator.dto.PlanDtos.ExtraWorkIn;
import com.intelligentallocator.dto.PlanDtos.PlanOut;
import com.intelligentallocator.dto.PlanDtos.PlanOverviewItem;
import com.intelligentallocator.dto.PlanDtos.PlanOverviewOut;
import com.intelligentallocator.dto.PlanDtos.PlanSummary;
import com.intelligentallocator.dto.PlanDtos.PlannerAttention;
import com.intelligentallocator.dto.PlanDtos.PlannerItem;
import com.intelligentallocator.dto.PlanDtos.PlannerOut;
import com.intelligentallocator.dto.PlanDtos.ReviewIn;
import com.intelligentallocator.dto.PlanDtos.TaskIn;
import com.intelligentallocator.dto.PlanDtos.TaskOut;
import com.intelligentallocator.dto.PlanDtos;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationPlanRepository;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.PlanTaskRepository;
import com.intelligentallocator.repository.ProblemRepository;
import com.intelligentallocator.repository.TaskCommentRepository;
import com.intelligentallocator.repository.UserRepository;
import com.intelligentallocator.repository.WeeklyGoalRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.util.TextNorm;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project tracking: the daily plan of an accepted allocation, its approval by the employer, and the employee's check-ins.
 *
 * Flow: the employee drafts tasks (what, which day, how long), submits, the employer approves or asks for changes, and once approved the
 * employee checks tasks off day by day. Editing the plan after approval puts the revision back in front of the employer, while check-ins on
 * already approved work carry on meanwhile.
 *
 * Every write takes the same locks as the allocation workflow, in the same order (employee profile, problem, allocation), so the per-day
 * capacity check cannot be raced by two requests and a plan edit cannot interleave with an allocation being cancelled or completed.
 */
@Service
public class PlanService {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @PersistenceContext
    private EntityManager em;

    private final AllocationRepository allocations;
    private final AllocationPlanRepository plans;
    private final PlanTaskRepository tasks;
    private final TaskCommentRepository comments;
    private final ProblemRepository problems;
    private final UserRepository users;
    private final WeeklyGoalRepository goals;
    private final NotificationService notifications;
    private final AuditService audit;
    private final PlanHistory history;
    private final Clock clock;

    public PlanService(AllocationRepository allocations, AllocationPlanRepository plans, PlanTaskRepository tasks, TaskCommentRepository comments, ProblemRepository problems,
                       UserRepository users, WeeklyGoalRepository goals, NotificationService notifications, AuditService audit, PlanHistory history, Clock clock) {
        this.allocations = allocations;
        this.plans = plans;
        this.tasks = tasks;
        this.comments = comments;
        this.problems = problems;
        this.users = users;
        this.goals = goals;
        this.notifications = notifications;
        this.audit = audit;
        this.history = history;
        this.clock = clock;
    }

    private LocalDate today() { return LocalDate.now(clock); }
    private static LocalDateTime now() { return LocalDateTime.now(ZoneOffset.UTC); }

    // ----------------------------------------------------------------------------------------------- access
    /** The allocation, its problem, and which side the caller is on. */
    private record Ctx(Allocation allocation, Problem problem, String side) {}

    /** Anybody else (another employer, another employee, an admin) gets a plain 404, exactly as if the allocation did not exist. */
    private Ctx load(AuthUser user, long allocationId, boolean lock) {
        Allocation a = allocations.findById(allocationId).orElse(null);
        if (a == null) throw ApiException.notFound("Allocation not found");
        Problem p = problems.findById(a.getProblemId()).orElseThrow();
        String side = null;
        if (user.isEmployee() && a.getEmployeeId().equals(user.id())) side = "employee";
        else if (user.isEmployer() && p.getEmployerId().equals(user.id())) side = "employer";
        if (side == null) throw ApiException.notFound("Allocation not found");
        if (lock) {
            lockFresh(EmployeeProfile.class, a.getEmployeeId());
            p = lockFresh(Problem.class, a.getProblemId());
            a = lockFresh(Allocation.class, a.getId());
        }
        return new Ctx(a, p, side);
    }

    private <T> T lockFresh(Class<T> type, Object id) {
        T entity = em.find(type, id);
        if (entity != null) em.refresh(entity, LockModeType.PESSIMISTIC_WRITE);
        return entity;
    }

    private AllocationPlan plan(long allocationId, boolean create) {
        AllocationPlan plan = plans.findById(allocationId).orElse(null);
        if (plan == null && create) {
            plan = new AllocationPlan();
            plan.setAllocationId(allocationId);
            plan.setStatus(PlanStatus.DRAFT);
            em.persist(plan);
            em.flush();
        }
        return plan;
    }

    private static boolean shownToEmployer(AllocationPlan plan) { return plan != null && (plan.getStatus() != PlanStatus.DRAFT || plan.getApprovedAt() != null); }

    private static void requireEmployeeEdit(Ctx c) {
        if (!"employee".equals(c.side())) throw ApiException.forbidden("Only the employee writes the plan; you can approve it or ask for changes.");
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) {
            throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ", so its plan can no longer be changed.");
        }
    }

    /** Both people on the assignment can shape the plan: the employee (the employer then approves again) and the employer directly. */
    private static void requireEditor(Ctx c) {
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) {
            throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ", so its plan can no longer be changed.");
        }
    }

    /** A structural change is something the employer has not seen: the plan goes back to draft and must be submitted again. */
    private static void reopenForReview(AllocationPlan plan) {
        plan.setStatus(PlanStatus.DRAFT);
        plan.setRevision(plan.getRevision() + 1);
    }

    /**
     * Call after a structural change has been written. The employee's change goes back to the employer for approval. The employer's change IS the
     * approved plan: it is recorded as approved at once and the employee is told.
     */
    private void changed(Ctx c, AuthUser user) {
        long allocationId = c.allocation().getId();
        AllocationPlan plan = plan(allocationId, true);
        PlanStatus before = plan.getStatus();
        if ("employee".equals(c.side())) {
            reopenForReview(plan);
            plans.saveAndFlush(plan);
            history.record(allocationId, "employee_edit", before, plan.getStatus(), user.id(), "EMPLOYEE", "The employee changed the plan; it goes back to the employer for approval", plan.getRevision());
            return;
        }
        tasks.flush();
        plan.setStatus(PlanStatus.APPROVED);
        plan.setRevision(plan.getRevision() + 1);
        if (plan.getApprovedAt() == null) plan.setApprovedAt(now());
        plan.setReviewedAt(now());
        plan.setReviewerId(user.id());
        plan.setApprovedDigest(PlanRules.digest(tasks.findOfAllocation(allocationId)));
        plans.saveAndFlush(plan);
        history.record(allocationId, "employer_edit", before, PlanStatus.APPROVED, user.id(), "EMPLOYER", "The employer changed the plan; it stays approved", plan.getRevision());
        User owner = users.findById(c.problem().getEmployerId()).orElseThrow();
        String who = owner.getCompany() == null || owner.getCompany().isBlank() ? "The employer" : owner.getCompany();
        notifications.notify(c.allocation().getEmployeeId(), "plan.updated", who + " changed your plan", c.problem().getTitle(), "/plans/" + allocationId);
    }

    private PlanTask ownTask(long allocationId, long taskId) {
        PlanTask t = tasks.findById(taskId).orElse(null);
        if (t == null || !t.getAllocationId().equals(allocationId)) throw ApiException.notFound("Task not found");
        return t;
    }

    // ----------------------------------------------------------------------------------------------- mapping
    private TaskOut taskOut(PlanTask t, LocalDate now, int commentCount) {
        return new TaskOut(t.getId(), t.getTitle(), t.getDescription(), t.getPlannedDate(), t.getEstimatedMinutes() / 60.0, t.getStatus().name(), t.getCompletedAt(),
            t.getActualMinutes() != null && t.getActualMinutes() > 0 ? t.getActualMinutes() / 60.0 : null, t.getCompletionNote(), PlanRules.isOverdue(t, now), commentCount, t.getWeeklyGoalId(), t.getRationale(), t.getOrigin(), t.isExtra(),
            t.getPhase(), t.getPriority(), com.intelligentallocator.blueprint.SourceJson.read(t.getSources()));
    }

    private PlanOut planOut(Ctx c) {
        Allocation a = c.allocation();
        AllocationPlan plan = plans.findById(a.getId()).orElse(null);
        PlanStatus status = plan != null ? plan.getStatus() : PlanStatus.DRAFT;
        boolean visible = "employee".equals(c.side()) || shownToEmployer(plan);
        List<PlanTask> list = visible ? tasks.findOfAllocation(a.getId()) : List.of();
        LocalDate now = today();
        boolean live = a.getStatus() == AllocationStatus.ACCEPTED;
        Map<Long, Integer> counts = new HashMap<>();
        if (visible) for (Object[] row : comments.countsByTask(a.getId())) counts.put(((Number) row[0]).longValue(), ((Number) row[1]).intValue());
        boolean modified = plan != null && plan.getApprovedAt() != null && plan.getApprovedDigest() != null && visible && !plan.getApprovedDigest().equals(PlanRules.digest(list));
        boolean employee = "employee".equals(c.side());
        boolean employer = "employer".equals(c.side());
        PlanRules.Summary s = PlanRules.summarise(list, now);
        User person = a.getEmployee() != null ? a.getEmployee() : users.findById(a.getEmployeeId()).orElseThrow();
        User owner = users.findById(c.problem().getEmployerId()).orElseThrow();
        return new PlanOut(a.getId(), c.problem().getTitle(), person.getFullName(), owner.getCompany(), a.getHoursPerWeek(), PlanRules.dailyCapacityMinutes(a) / 60.0,
            a.getStartDate(), a.getEndDate(), a.getStatus(), c.side(), status.name(), visible, plan != null ? plan.getRevision() : 0,
            plan != null ? plan.getSubmittedAt() : null, plan != null ? plan.getReviewedAt() : null, plan != null ? plan.getReviewerComment() : null,
            plan != null ? plan.getApprovedAt() : null, modified,
            list.stream().map(t -> taskOut(t, now, counts.getOrDefault(t.getId(), 0))).toList(),
            new PlanSummary(s.tasksTotal(), s.tasksDone(), s.unscheduled(), s.overdue(), s.plannedHours(), s.doneHours(), s.spentHours(), s.extraHours(), s.percent()),
            live,
            employee && live && (status == PlanStatus.DRAFT || status == PlanStatus.CHANGES_REQUESTED) && list.stream().anyMatch(t -> !t.isExtra()) && list.stream().allMatch(t -> t.getPlannedDate() != null),
            employer && live && status == PlanStatus.SUBMITTED,
            employee && live && plan != null && plan.getApprovedAt() != null,
            employer && live,
            PlanRules.health(list, plan != null && plan.getApprovedAt() != null, now),
            visible ? (int) list.stream().filter(t -> !t.isExtra() && t.getStatus() == TaskStatus.TODO).count() : 0,
            employee && live, plan != null && plan.isAutoGenerated(), plan != null ? plan.getClosedAt() : null,
            PlanRules.completion(list, live, plan != null && plan.getApprovedAt() != null));
    }

    // ----------------------------------------------------------------------------------------------- reading
    /** The plan's history, oldest first; visible to the two people on the assignment only (anybody else gets the plain 404 of {@link #load}). */
    @Transactional(readOnly = true)
    public List<com.intelligentallocator.dto.PlanDtos.PlanEventOut> history(AuthUser user, long allocationId) {
        Ctx c = load(user, allocationId, false);
        AllocationPlan plan = plan(allocationId, false);
        if ("employer".equals(c.side()) && !shownToEmployer(plan)) return List.of();      // a draft the employer was never shown has no history for them
        return history.list(allocationId);
    }

    @Transactional(readOnly = true)
    public PlanOut get(AuthUser user, long allocationId) { return planOut(load(user, allocationId, false)); }

    // ----------------------------------------------------------------------------------------------- editing (employee)
    @Transactional
    public PlanOut addTask(AuthUser user, long allocationId, TaskIn in) {
        Ctx c = load(user, allocationId, true);          // the lock makes the day-capacity check race-free
        requireEditor(c);
        in.validate();
        String title = TextNorm.clean(in.title()).trim();
        if (title.length() < 2) throw ApiException.unprocessable("title: must be 2 to 200 characters");
        int minutes = (int) Math.round(in.estimatedHours() * 60);
        PlanRules.checkMinutes(c.allocation(), minutes);
        List<PlanTask> existing = tasks.findOfAllocation(allocationId);
        if (existing.size() >= PlanRules.MAX_TASKS) throw ApiException.conflict("A plan holds at most " + PlanRules.MAX_TASKS + " tasks.");
        if (in.plannedDate() != null) PlanRules.checkDay(c.allocation(), in.plannedDate(), minutes, PlanRules.loadByDay(existing, null), today());
        PlanTask t = new PlanTask();
        t.setOrigin("employer".equals(c.side()) ? "EMPLOYER" : "EMPLOYEE");
        t.setAllocationId(allocationId);
        t.setTitle(title);
        t.setDescription(TextNorm.clean(in.desc()));
        t.setPlannedDate(in.plannedDate());
        t.setEstimatedMinutes(minutes);
        if (in.weeklyGoalId() != null) {
            WeeklyGoal goal = goals.findById(in.weeklyGoalId()).orElse(null);
            if (goal == null || !goal.getAllocationId().equals(allocationId)) throw ApiException.unprocessable("weekly_goal_id: that goal does not belong to this allocation");
            if (in.plannedDate() != null && (in.plannedDate().isBefore(goal.getWeekStart()) || in.plannedDate().isAfter(goal.getWeekStart().plusDays(6)))) {
                throw ApiException.unprocessable("planned_date: this goal is for the week of " + goal.getWeekStart() + ", so its tasks belong in that week");
            }
            t.setWeeklyGoalId(goal.getId());
        }
        if (in.rationale() != null && !in.rationale().isBlank()) t.setRationale(TextNorm.clean(in.rationale().trim()));
        tasks.saveAndFlush(t);
        changed(c, user);
        return planOut(c);
    }

    @Transactional
    public PlanOut editTask(AuthUser user, long allocationId, long taskId, PartialBody body) {
        Ctx c = load(user, allocationId, true);
        requireEditor(c);
        PlanTask task = ownTask(allocationId, taskId);
        if (task.isExtra()) throw ApiException.conflict("This is extra work the employee logged. The employee can remove an entry of their own.");
        if (task.getStatus() == TaskStatus.DONE) throw ApiException.conflict("This task is checked off. Undo the check-in first if it has to change.");
        String title = body.has("title") ? body.text("title", 2, 200) : null;
        String description = body.has("description") ? body.text("description", 0, 2000) : null;
        Double hours = body.number("estimated_hours", 0.25, 8);
        PlanDtos.requireQuarter(hours);
        LocalDate given = body.has("planned_date") ? body.date("planned_date") : task.getPlannedDate();
        int minutes = hours != null ? (int) Math.round(hours * 60) : task.getEstimatedMinutes();
        PlanRules.checkMinutes(c.allocation(), minutes);
        if (given != null && (!given.equals(task.getPlannedDate()) || minutes != task.getEstimatedMinutes())) {
            Map<LocalDate, Integer> loads = PlanRules.loadByDay(tasks.findOfAllocation(allocationId), task.getId());
            // A date that is already in the past may stay as it is (an overdue task); only a newly chosen day must still be ahead.
            LocalDate floor = !given.equals(task.getPlannedDate()) ? today() : (given.isBefore(today()) ? given : today());
            PlanRules.checkDay(c.allocation(), given, minutes, loads, floor);
        }
        if (task.getWeeklyGoalId() != null && given != null) {
            WeeklyGoal linked = goals.findById(task.getWeeklyGoalId()).orElse(null);
            if (linked != null && (given.isBefore(linked.getWeekStart()) || given.isAfter(linked.getWeekStart().plusDays(6)))) {
                throw ApiException.unprocessable("planned_date: this task serves the goal for the week of " + linked.getWeekStart() + ", so it must stay in that week");
            }
        }
        if (title != null) task.setTitle(title);
        if (description != null) task.setDescription(description);
        task.setEstimatedMinutes(minutes);
        task.setPlannedDate(given);
        tasks.saveAndFlush(task);
        changed(c, user);
        return planOut(c);
    }

    @Transactional
    public PlanOut deleteTask(AuthUser user, long allocationId, long taskId) {
        Ctx c = load(user, allocationId, true);
        requireEditor(c);
        PlanTask task = ownTask(allocationId, taskId);
        if (task.isExtra() && "employee".equals(c.side())) {            // the employee may take back an entry of their own extra-work log
            tasks.delete(task);
            tasks.flush();
            refreshDigest(allocationId);
            return planOut(c);
        }
        if (task.isExtra()) throw ApiException.conflict("This is extra work the employee logged. The employee can remove an entry of their own.");
        if (task.getStatus() == TaskStatus.DONE) throw ApiException.conflict("This task is checked off and counts as work done. Undo the check-in first if it was a mistake.");
        tasks.delete(task);
        tasks.flush();
        changed(c, user);
        return planOut(c);
    }

    /** "Fit into my days": put every task without a day on the first working day with room, in order. */
    @Transactional
    public PlanOut schedule(AuthUser user, long allocationId) {
        Ctx c = load(user, allocationId, true);
        requireEditor(c);
        int placed = PlanRules.autoSchedule(c.allocation(), tasks.findOfAllocation(allocationId).stream().filter(t -> !t.isExtra()).toList(), today());
        tasks.flush();
        changed(c, user);
        audit.action("plan.scheduled").actor(user).target("allocation", allocationId).detail("tasks", placed).write();
        return planOut(c);
    }

    /** Logging or removing done work is not a change of plan that needs approval: the approved fingerprint is simply brought up to date. */
    private void refreshDigest(long allocationId) {
        AllocationPlan plan = plan(allocationId, false);
        if (plan != null && plan.getApprovedDigest() != null) {
            plan.setApprovedDigest(PlanRules.digest(tasks.findOfAllocation(allocationId)));
            plans.saveAndFlush(plan);
        }
    }

    /**
     * The employee logs work the plan did not contain. It is recorded as done with the hours spent, shown beside the plan (it never changes the
     * progress percentage) and counted in the timesheet. The employer is told.
     */
    @Transactional
    public PlanOut addExtraWork(AuthUser user, long allocationId, ExtraWorkIn in) {
        Ctx c = load(user, allocationId, true);
        if (!"employee".equals(c.side())) throw ApiException.forbidden("Only the employee logs extra work.");
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) {
            throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ", so work can no longer be logged on it.");
        }
        in.validate();
        String title = TextNorm.clean(in.title()).trim();
        if (title.length() < 2) throw ApiException.unprocessable("title: must be 2 to 200 characters");
        LocalDate now = today();
        LocalDate day = in.day() != null ? in.day() : now;
        if (day.isAfter(now)) throw ApiException.unprocessable("Extra work is logged for today or an earlier day, never in the future.");
        if (day.isBefore(c.allocation().getStartDate())) throw ApiException.unprocessable("This assignment started on " + c.allocation().getStartDate() + "; choose that day or later.");
        if (tasks.findOfAllocation(allocationId).size() >= PlanRules.MAX_TASKS) throw ApiException.conflict("A plan holds at most " + PlanRules.MAX_TASKS + " tasks.");
        int minutes = (int) Math.round(in.hoursSpent() * 60);
        PlanTask t = new PlanTask();
        t.setAllocationId(allocationId);
        t.setTitle(title);
        t.setDescription(TextNorm.clean(in.desc()));
        t.setPlannedDate(day);
        t.setEstimatedMinutes(minutes);
        t.setStatus(TaskStatus.DONE);
        t.setCompletedAt(now());
        t.setActualMinutes(minutes);
        t.setOrigin("EMPLOYEE");
        t.setExtra(true);
        tasks.saveAndFlush(t);
        refreshDigest(allocationId);
        AllocationPlan extraPlan = plan(allocationId, false);
        if (extraPlan != null) history.record(allocationId, "extra_work", extraPlan.getStatus(), extraPlan.getStatus(), user.id(), "EMPLOYEE",
            PlanRules.g(in.hoursSpent()) + " h of extra work: " + title, extraPlan.getRevision());
        notifications.notify(c.problem().getEmployerId(), "plan.extra", user.fullName() + " logged " + PlanRules.g(in.hoursSpent()) + " h of extra work",
            c.problem().getTitle() + ": " + title, "/plans/" + allocationId);
        audit.action("plan.extra_work").actor(user).target("allocation", allocationId).detail("hours", in.hoursSpent()).detail("day", day.toString()).write();
        return planOut(c);
    }

    // ----------------------------------------------------------------------------------------------- approval
    @Transactional
    public PlanOut submit(AuthUser user, long allocationId) {
        Ctx c = load(user, allocationId, true);
        requireEmployeeEdit(c);
        AllocationPlan plan = plan(allocationId, true);
        List<PlanTask> list = tasks.findOfAllocation(allocationId).stream().filter(t -> !t.isExtra()).toList();
        if (plan.getStatus() == PlanStatus.SUBMITTED) throw ApiException.conflict("The plan is already with the employer.");
        if (plan.getStatus() == PlanStatus.APPROVED) throw ApiException.conflict("The plan is approved and has not changed since.");
        if (list.isEmpty()) throw ApiException.unprocessable("Add at least one task before submitting the plan.");
        if (list.stream().anyMatch(t -> t.getPlannedDate() == null)) throw ApiException.unprocessable("Every task needs a day. Use \"Fit into my days\" or choose dates.");
        PlanStatus beforeSubmit = plan.getStatus();
        plan.setStatus(PlanStatus.SUBMITTED);
        plan.setSubmittedAt(now());
        plan.setReviewerComment(null);
        plans.saveAndFlush(plan);
        history.record(allocationId, "submitted", beforeSubmit, PlanStatus.SUBMITTED, user.id(), "EMPLOYEE", list.size() + " tasks sent for approval", plan.getRevision());
        notifications.notify(c.problem().getEmployerId(), "plan.submitted", user.fullName() + " sent a plan for approval", c.problem().getTitle(), "/plans/" + allocationId);
        audit.action("plan.submitted").actor(user).target("allocation", allocationId).detail("tasks", list.size()).detail("revision", plan.getRevision()).write();
        return planOut(c);
    }

    @Transactional
    public PlanOut review(AuthUser user, long allocationId, ReviewIn in) {
        Ctx c = load(user, allocationId, true);
        in.validate();
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ".");
        AllocationPlan plan = plan(allocationId, false);
        if (plan == null) throw ApiException.conflict("There is no submitted plan waiting for review (the employee may have changed it again).");
        em.refresh(plan);
        if (plan.getStatus() != PlanStatus.SUBMITTED) throw ApiException.conflict("There is no submitted plan waiting for review (the employee may have changed it again).");
        boolean approve = "APPROVE".equals(in.decision());
        PlanStatus beforeReview = plan.getStatus();
        plan.setReviewedAt(now());
        plan.setReviewerId(user.id());
        plan.setReviewerComment(in.cleanComment());
        if (approve) {
            plan.setStatus(PlanStatus.APPROVED);
            plan.setApprovedAt(now());
            plan.setApprovedDigest(PlanRules.digest(tasks.findOfAllocation(allocationId)));
        } else {
            plan.setStatus(PlanStatus.CHANGES_REQUESTED);
        }
        plans.saveAndFlush(plan);
        history.record(allocationId, approve ? "approved" : "changes_requested", beforeReview, plan.getStatus(), user.id(), "EMPLOYER", in.cleanComment(), plan.getRevision());
        notifications.notify(c.allocation().getEmployeeId(), approve ? "plan.approved" : "plan.changes_requested", approve ? "Your plan was approved" : "Your plan needs changes",
            in.cleanComment() != null ? in.cleanComment() : c.problem().getTitle(), "/plans/" + allocationId);
        audit.action(approve ? "plan.approved" : "plan.changes_requested").actor(user).target("allocation", allocationId).detail("revision", plan.getRevision()).write();
        return planOut(c);
    }

    // ----------------------------------------------------------------------------------------------- check-in (employee)
    @Transactional
    public PlanOut checkIn(AuthUser user, long allocationId, long taskId, CheckInIn in) {
        Ctx c = load(user, allocationId, true);
        in.validate();
        if (!"employee".equals(c.side())) throw ApiException.forbidden("Only the employee checks tasks off.");
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) {
            throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ", so tasks can no longer be checked in.");
        }
        AllocationPlan plan = plan(allocationId, false);
        if (plan == null || plan.getApprovedAt() == null) throw ApiException.conflict("The employer has not approved the plan yet. Submit it, and check tasks off once it is approved.");
        PlanTask task = ownTask(allocationId, taskId);
        if (task.isExtra()) throw ApiException.conflict("Extra work is already recorded as done; remove the entry if it was a mistake.");
        if (task.getPlannedDate() == null) throw ApiException.conflict("This task has no day yet, so it is not part of the approved plan.");
        if (in.done()) {
            task.setStatus(TaskStatus.DONE);
            task.setCompletedAt(now());
            task.setActualMinutes(in.hoursSpent() != null && in.hoursSpent() > 0 ? (int) Math.round(in.hoursSpent() * 60) : task.getEstimatedMinutes());
            task.setCompletionNote(in.text().isEmpty() ? null : TextNorm.clean(in.text()));
        } else {
            task.setStatus(TaskStatus.TODO);
            task.setCompletedAt(null);
            task.setActualMinutes(null);
            task.setCompletionNote(null);
        }
        tasks.saveAndFlush(task);                       // the count below must see this very check-in
        if (in.done() && tasks.countByAllocationIdAndStatus(allocationId, TaskStatus.TODO) == 0) {
            history.record(allocationId, "all_tasks_done", plan.getStatus(), plan.getStatus(), user.id(), "EMPLOYEE", "Every planned task is checked off; the project can be completed", plan.getRevision());
            notifications.notify(c.problem().getEmployerId(), "plan.all_done", user.fullName() + " checked off every planned task",
                c.problem().getTitle() + ": you can complete the project and release them.", "/plans/" + allocationId);
        }
        audit.action(in.done() ? "task.checked_in" : "task.check_in_undone").actor(user).target("task", task.getId()).detail("allocation_id", allocationId).write();
        return planOut(c);
    }

    // ----------------------------------------------------------------------------------------------- views across allocations
    /** The employee's daily planner: what is late, what is due today, what comes next, and which plans still need writing. */
    @Transactional(readOnly = true)
    public PlannerOut planner(AuthUser user, int days) {
        LocalDate now = today();
        List<Allocation> mine = allocations.findByEmployeeIdAndStatus(user.id(), AllocationStatus.ACCEPTED);
        Map<Long, AllocationPlan> planById = plans.findByAllocationIdIn(mine.stream().map(Allocation::getId).toList()).stream()
            .collect(Collectors.toMap(AllocationPlan::getAllocationId, p -> p));
        Map<Long, String> titles = new HashMap<>();
        for (Allocation a : mine) titles.put(a.getId(), problems.findById(a.getProblemId()).orElseThrow().getTitle());
        List<Long> approved = planById.values().stream().filter(p -> p.getApprovedAt() != null).map(AllocationPlan::getAllocationId).toList();
        List<PlannerItem> overdue = new ArrayList<>(), dueToday = new ArrayList<>(), upcoming = new ArrayList<>();
        LocalDate horizon = now.plusDays(days);
        if (!approved.isEmpty()) {
            for (PlanTask t : tasks.findScheduledOf(approved)) {
                PlannerItem item = PlannerItem.of(taskOut(t, now, 0), t.getAllocationId(), titles.get(t.getAllocationId()));
                LocalDate d = t.getPlannedDate();
                if (t.getStatus() == TaskStatus.TODO && d.isBefore(now)) overdue.add(item);
                else if (d.equals(now)) dueToday.add(item);
                else if (d.isAfter(now) && !d.isAfter(horizon) && t.getStatus() == TaskStatus.TODO) upcoming.add(item);
            }
        }
        List<PlannerAttention> attention = new ArrayList<>();
        for (Allocation a : mine) {
            AllocationPlan p = planById.get(a.getId());
            PlanStatus st = p != null ? p.getStatus() : PlanStatus.DRAFT;
            if (st == PlanStatus.CHANGES_REQUESTED) attention.add(new PlannerAttention(a.getId(), titles.get(a.getId()), st.name(), "The employer asked for changes to your plan."));
            else if (p == null || (st == PlanStatus.DRAFT && p.getApprovedAt() == null)) attention.add(new PlannerAttention(a.getId(), titles.get(a.getId()), "DRAFT", "No plan yet: write one so the employer can approve it."));
        }
        return new PlannerOut(now, overdue, dueToday, upcoming, attention);
    }

    /** For the employer: every running allocation with its plan state and progress, and how many plans wait for a decision. */
    @Transactional(readOnly = true)
    public PlanOverviewOut overview(AuthUser user) {
        LocalDate now = today();
        List<Allocation> running = new ArrayList<>(allocations.findOfEmployerWithStatus(user.id(), AllocationStatus.ACCEPTED));
        // the portfolio also shows the 20 most recently completed projects, so a finished plan stays visible with its final status
        allocations.findOfEmployerWithStatus(user.id(), AllocationStatus.COMPLETED).stream().sorted(Comparator.comparingLong(Allocation::getId).reversed()).limit(20).forEach(running::add);
        List<Long> ids = running.stream().map(Allocation::getId).toList();
        Map<Long, AllocationPlan> planById = new HashMap<>();
        Map<Long, List<PlanTask>> byAllocation = new HashMap<>();
        if (!ids.isEmpty()) {
            plans.findByAllocationIdIn(ids).forEach(p -> planById.put(p.getAllocationId(), p));
            tasks.findByAllocationIdIn(ids).forEach(t -> byAllocation.computeIfAbsent(t.getAllocationId(), k -> new ArrayList<>()).add(t));
        }
        List<PlanOverviewItem> items = new ArrayList<>();
        for (Allocation a : running) {
            AllocationPlan p = planById.get(a.getId());
            boolean visible = shownToEmployer(p);
            List<PlanTask> list = visible ? byAllocation.getOrDefault(a.getId(), List.of()) : List.of();
            PlanRules.Summary s = PlanRules.summarise(list, now);
            Problem problem = problems.findById(a.getProblemId()).orElseThrow();
            User person = users.findById(a.getEmployeeId()).orElseThrow();
            items.add(new PlanOverviewItem(a.getId(), a.getProblemId(), problem.getTitle(), person.getFullName(), visible ? p.getStatus().name() : "NOT_SUBMITTED",
                visible ? p.getSubmittedAt() : null, s.tasksTotal(), s.tasksDone(), s.overdue(), s.percent(), PlanRules.health(list, p != null && p.getApprovedAt() != null, now),
                a.getStatus() == AllocationStatus.ACCEPTED && PlanRules.completion(list, true, p != null && p.getApprovedAt() != null).readyToComplete(), p != null ? p.getClosedAt() : null));
        }
        return new PlanOverviewOut((int) items.stream().filter(i -> "SUBMITTED".equals(i.planStatus())).count(), items);
    }

    // ----------------------------------------------------------------------------------------------- export
    /** A spreadsheet must never run a typed cell as a formula, so a cell that starts like one is prefixed with an apostrophe. */
    static String cell(Object value) {
        String text = value == null ? "" : value.toString();
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) text = "'" + text;
        return text;
    }

    private static String csvField(String s) {
        boolean quote = s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0;
        return quote ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }

    private static String csvRow(List<String> fields) { return fields.stream().map(PlanService::csvField).collect(Collectors.joining(",")) + "\r\n"; }

    @Transactional(readOnly = true)
    public byte[] exportCsv(AuthUser user, long allocationId) {
        PlanOut out = planOut(load(user, allocationId, false));
        StringBuilder sb = new StringBuilder();
        sb.append(csvRow(List.of("Day", "Task", "Description", "Estimated hours", "Status", "Hours spent", "Checked off at (UTC)", "Note", "Extra work")));
        for (TaskOut t : out.tasks()) {
            sb.append(csvRow(List.of(cell(t.plannedDate()), cell(t.title()), cell(t.description()), PlanRules.g(t.estimatedHours()), t.status(),
                t.actualHours() == null ? "" : PlanRules.g(t.actualHours()), cell(t.completedAt() == null ? null : t.completedAt().format(STAMP)), cell(t.completionNote()), t.isExtra() ? "yes" : "")));
        }
        audit.action("plan.exported").actor(user).target("allocation", allocationId).write();
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // ----------------------------------------------------------------------------------------------- comments
    private record TaskCtx(Ctx ctx, PlanTask task) {}

    private TaskCtx commentAccess(AuthUser user, long allocationId, long taskId) {
        Ctx c = load(user, allocationId, false);
        // a draft the employer has not been shown does not exist for them
        if ("employer".equals(c.side()) && !shownToEmployer(plans.findById(allocationId).orElse(null))) throw ApiException.notFound("Task not found");
        return new TaskCtx(c, ownTask(allocationId, taskId));
    }

    private List<CommentOut> commentList(AuthUser user, Ctx c, PlanTask task) {
        List<TaskComment> rows = comments.findByTaskIdOrderByCreatedAtAscIdAsc(task.getId());
        Map<Long, User> authors = new HashMap<>();
        users.findAllById(rows.stream().map(TaskComment::getAuthorId).distinct().toList()).forEach(u -> authors.put(u.getId(), u));
        List<CommentOut> out = new ArrayList<>();
        for (TaskComment r : rows) {
            User u = authors.get(r.getAuthorId());
            out.add(new CommentOut(r.getId(), u != null ? u.getFullName() : "Former user", r.getAuthorId().equals(user.id()),
                r.getAuthorId().equals(c.allocation().getEmployeeId()) ? "employee" : "employer", r.getBody(), r.getCreatedAt()));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public List<CommentOut> listComments(AuthUser user, long allocationId, long taskId) {
        TaskCtx tc = commentAccess(user, allocationId, taskId);
        return commentList(user, tc.ctx(), tc.task());
    }

    @Transactional
    public List<CommentOut> addComment(AuthUser user, long allocationId, long taskId, CommentIn in) {
        TaskCtx tc = commentAccess(user, allocationId, taskId);
        Ctx c = tc.ctx();
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) {
            throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ", so the discussion is closed.");
        }
        String body = TextNorm.clean(in.body()).trim();
        if (body.isEmpty()) throw ApiException.unprocessable("body: must not be empty");
        TaskComment row = new TaskComment();
        row.setTaskId(tc.task().getId());
        row.setAllocationId(allocationId);
        row.setAuthorId(user.id());
        row.setBody(body);
        comments.saveAndFlush(row);
        Long other = "employee".equals(c.side()) ? c.problem().getEmployerId() : c.allocation().getEmployeeId();
        notifications.notify(other, "task.comment", user.fullName() + " commented on a task", tc.task().getTitle() + ": " + (body.length() > 200 ? body.substring(0, 200) : body), "/plans/" + allocationId);
        return commentList(user, c, tc.task());
    }
}
