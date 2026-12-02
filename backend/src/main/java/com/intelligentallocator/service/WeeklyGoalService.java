package com.intelligentallocator.service;

import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationPlan;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.PlanStatus;
import com.intelligentallocator.domain.PlanTask;
import com.intelligentallocator.domain.Problem;
import com.intelligentallocator.domain.ProblemRequirement;
import com.intelligentallocator.domain.TaskStatus;
import com.intelligentallocator.domain.WeeklyGoal;
import com.intelligentallocator.dto.WeekDtos.GoalIn;
import com.intelligentallocator.dto.WeekDtos.GoalOut;
import com.intelligentallocator.dto.WeekDtos.GoalPatch;
import com.intelligentallocator.dto.WeekDtos.ProposalOut;
import com.intelligentallocator.dto.WeekDtos.ProposedGoal;
import com.intelligentallocator.dto.WeekDtos.ProposedTask;
import com.intelligentallocator.dto.WeekDtos.TaskProposalOut;
import com.intelligentallocator.dto.WeekDtos.WeekOut;
import com.intelligentallocator.dto.WeekDtos.WeeksOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.AllocationPlanRepository;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.EmployeeSkillRepository;
import com.intelligentallocator.repository.PlanTaskRepository;
import com.intelligentallocator.repository.ProblemRepository;
import com.intelligentallocator.repository.WeeklyGoalRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.util.TextNorm;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Weekly goals and the planner behind them.
 *
 * <p>The employer decides what each week of an accepted allocation must achieve, by hand or by taking the planner's explained proposal; the
 * employee turns a goal into daily tasks, again by hand or from an explained proposal; the existing plan approval and check-ins do the rest.
 * Goals can never add up to more than the weekly hours the employee accepted, so the capacity promise made at allocation time still holds.
 */
@Service
public class WeeklyGoalService {
    static final int MAX_GOALS_PER_WEEK = 20;
    static final int MAX_WEEKS_LISTED = 60;

    @PersistenceContext
    private EntityManager em;

    private final AllocationRepository allocations;
    private final AllocationPlanRepository plans;
    private final PlanTaskRepository tasks;
    private final WeeklyGoalRepository goals;
    private final ProblemRepository problems;
    private final EmployeeSkillRepository employeeSkills;
    private final NotificationService notifications;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public WeeklyGoalService(AllocationRepository allocations, AllocationPlanRepository plans, PlanTaskRepository tasks, WeeklyGoalRepository goals, ProblemRepository problems,
                             EmployeeSkillRepository employeeSkills, NotificationService notifications, AuditService audit, JdbcTemplate jdbc, Clock clock) {
        this.allocations = allocations;
        this.plans = plans;
        this.tasks = tasks;
        this.goals = goals;
        this.problems = problems;
        this.employeeSkills = employeeSkills;
        this.notifications = notifications;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    private LocalDate today() { return LocalDate.now(clock); }

    private record Ctx(Allocation allocation, Problem problem, String side) {}

    /** Same rule as the plan: only the two people on the allocation see it; anybody else gets a plain 404. */
    private Ctx load(AuthUser user, long allocationId, boolean lock) {
        Allocation a = allocations.findById(allocationId).orElse(null);
        if (a == null) throw ApiException.notFound("Allocation not found");
        Problem p = problems.findById(a.getProblemId()).orElseThrow();
        String side = null;
        if (user.isEmployee() && a.getEmployeeId().equals(user.id())) side = "employee";
        else if (user.isEmployer() && p.getEmployerId().equals(user.id())) side = "employer";
        if (side == null) throw ApiException.notFound("Allocation not found");
        if (lock) {
            Allocation fresh = em.find(Allocation.class, a.getId());
            if (fresh != null) { em.refresh(fresh, LockModeType.PESSIMISTIC_WRITE); a = fresh; }
        }
        return new Ctx(a, p, side);
    }

    private static void requireLive(Ctx c) {
        if (c.allocation().getStatus() != AllocationStatus.ACCEPTED) throw ApiException.conflict("This allocation is " + c.allocation().getStatus().name().toLowerCase() + ", so its weeks can no longer be planned.");
    }

    static LocalDate mondayOf(LocalDate d) { return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)); }

    private static int agreedWeekMinutes(Allocation a) { return a.getHoursPerWeek() * 60; }

    /** Working days of the week that lie inside the allocation's period (and not before {@code from}). */
    static List<LocalDate> workdays(Allocation a, LocalDate weekStart, LocalDate from) {
        PlanRules.Window w = PlanRules.window(a);
        List<LocalDate> days = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            LocalDate d = weekStart.plusDays(i);
            if (d.isBefore(w.first()) || d.isAfter(w.last()) || d.isBefore(from)) continue;
            days.add(d);
        }
        return days;
    }

    private void requireWeekInside(Allocation a, LocalDate weekStart) {
        PlanRules.Window w = PlanRules.window(a);
        LocalDate weekEnd = weekStart.plusDays(6);
        if (weekEnd.isBefore(w.first()) || weekStart.isAfter(w.last())) throw ApiException.unprocessable("That week is outside the period of this allocation (" + w.first() + " to " + w.last() + ").");
        if (weekEnd.isBefore(today())) throw ApiException.unprocessable("That week is over. Goals can only be set for the current week or later ones.");
    }

    private boolean tasksVisible(Ctx c) {
        if ("employee".equals(c.side())) return true;
        AllocationPlan plan = plans.findById(c.allocation().getId()).orElse(null);
        return plan != null && (plan.getStatus() != PlanStatus.DRAFT || plan.getApprovedAt() != null);
    }

    // ----------------------------------------------------------------------------------------------- reading
    @Transactional(readOnly = true)
    public WeeksOut weeks(AuthUser user, long allocationId) {
        Ctx c = load(user, allocationId, false);
        Allocation a = c.allocation();
        List<WeeklyGoal> all = goals.findByAllocationIdOrderByWeekStartAscPositionAscIdAsc(allocationId);
        List<PlanTask> list = tasksVisible(c) ? tasks.findOfAllocation(allocationId) : List.of();
        Map<Long, List<PlanTask>> byGoal = new HashMap<>();
        for (PlanTask t : list) if (t.getWeeklyGoalId() != null) byGoal.computeIfAbsent(t.getWeeklyGoalId(), k -> new ArrayList<>()).add(t);
        Map<Long, String> requirementLabels = new HashMap<>();
        for (ProblemRequirement r : c.problem().getRequirements()) requirementLabels.put(r.getId(), r.getLabel());
        LocalDate today = today();
        LocalDate currentWeek = mondayOf(today);
        TreeMap<LocalDate, List<WeeklyGoal>> grouped = new TreeMap<>();
        for (WeeklyGoal g : all) grouped.computeIfAbsent(g.getWeekStart(), k -> new ArrayList<>()).add(g);
        PlanRules.Window w = PlanRules.window(a);
        if (a.getStatus() == AllocationStatus.ACCEPTED && !currentWeek.plusDays(6).isBefore(w.first()) && !currentWeek.isAfter(w.last())) grouped.computeIfAbsent(currentWeek, k -> new ArrayList<>());
        List<WeekOut> weeks = new ArrayList<>();
        for (Map.Entry<LocalDate, List<WeeklyGoal>> e : grouped.entrySet()) {
            LocalDate start = e.getKey();
            List<GoalOut> outs = new ArrayList<>();
            int assigned = 0, planned = 0, done = 0;
            for (WeeklyGoal g : e.getValue()) {
                GoalOut out = goalOut(g, byGoal.getOrDefault(g.getId(), List.of()), requirementLabels, today);
                outs.add(out);
                assigned += g.getTargetMinutes();
                planned += (int) Math.round(out.plannedHours() * 60);
                done += (int) Math.round(out.doneHours() * 60);
            }
            int capacity = Math.min(agreedWeekMinutes(a), workdays(a, start, LocalDate.MIN).size() * PlanRules.dailyCapacityMinutes(a));
            weeks.add(new WeekOut(start, start.plusDays(6), capacity / 60.0, assigned / 60.0, planned / 60.0, done / 60.0, start.equals(currentWeek), outs));
        }
        Collections.reverse(weeks);
        if (weeks.size() > MAX_WEEKS_LISTED) weeks = new ArrayList<>(weeks.subList(0, MAX_WEEKS_LISTED));
        return new WeeksOut(allocationId, c.side(), "employer".equals(c.side()) && a.getStatus() == AllocationStatus.ACCEPTED, a.getHoursPerWeek(), weeks);
    }

    private GoalOut goalOut(WeeklyGoal g, List<PlanTask> linked, Map<Long, String> requirementLabels, LocalDate today) {
        int planned = linked.stream().mapToInt(PlanTask::getEstimatedMinutes).sum();
        int doneMinutes = linked.stream().filter(t -> t.getStatus() == TaskStatus.DONE).mapToInt(t -> t.getActualMinutes() != null && t.getActualMinutes() > 0 ? t.getActualMinutes() : t.getEstimatedMinutes()).sum();
        int doneCount = (int) linked.stream().filter(t -> t.getStatus() == TaskStatus.DONE).count();
        String status;
        if (linked.isEmpty()) status = g.getWeekStart().plusDays(6).isBefore(today) ? "MISSED" : "NOT_PLANNED";
        else if (doneCount == linked.size()) status = "DONE";
        else status = g.getWeekStart().plusDays(6).isBefore(today) ? "MISSED" : "IN_PROGRESS";
        return new GoalOut(g.getId(), g.getWeekStart(), g.getPosition(), g.getTitle(), g.getDescription(), g.getRequirementId(), g.getRequirementId() == null ? null : requirementLabels.get(g.getRequirementId()),
            g.getTargetMinutes() / 60.0, g.getSource(), g.getRationale(), linked.size(), doneCount, planned / 60.0, doneMinutes / 60.0, status);
    }

    // ----------------------------------------------------------------------------------------------- setting goals (employer)
    @Transactional
    public GoalOut addGoal(AuthUser user, long allocationId, GoalIn in) {
        Ctx c = load(user, allocationId, true);
        if (!"employer".equals(c.side())) throw ApiException.forbidden("Only the employer sets the weekly goals.");
        requireLive(c);
        in.validate();
        Allocation a = c.allocation();
        LocalDate week = in.weekStart();
        if (week.getDayOfWeek() != DayOfWeek.MONDAY) throw ApiException.unprocessable("week_start: must be the Monday of the week");
        requireWeekInside(a, week);
        String title = TextNorm.clean(in.title()).trim();
        if (title.length() < 2) throw ApiException.unprocessable("title: must be 2 to 200 characters");
        int minutes = (int) Math.round(in.targetHours() * 60);
        Long requirementId = in.requirementId();
        if (requirementId != null && c.problem().getRequirements().stream().noneMatch(r -> r.getId().equals(requirementId))) throw ApiException.unprocessable("requirement_id: not a requirement of this problem");
        List<WeeklyGoal> existing = goals.findByAllocationIdAndWeekStartOrderByPositionAscIdAsc(allocationId, week);
        if (existing.size() >= MAX_GOALS_PER_WEEK) throw ApiException.conflict("A week holds at most " + MAX_GOALS_PER_WEEK + " goals.");
        checkAgreedHours(a, existing, null, minutes);
        WeeklyGoal g = new WeeklyGoal();
        g.setAllocationId(allocationId);
        g.setWeekStart(week);
        g.setPosition(existing.size() + 1);
        g.setTitle(title);
        g.setDescription(TextNorm.clean(in.desc()));
        g.setRequirementId(requirementId);
        g.setTargetMinutes(minutes);
        g.setSource(in.origin());
        g.setRationale(in.rationale() == null || in.rationale().isBlank() ? null : TextNorm.clean(in.rationale().trim()));
        g.setCreatedBy(user.id());
        goals.saveAndFlush(g);
        notifications.notify(a.getEmployeeId(), "week.goal", "New weekly goal: " + title, c.problem().getTitle() + ", week of " + week, "/plans/" + allocationId);
        audit.action("week.goal.created").actor(user).target("allocation", allocationId).detail("goal_id", g.getId()).detail("source", g.getSource()).detail("minutes", minutes).write();
        return goalOut(g, List.of(), labels(c), today());
    }

    @Transactional
    public GoalOut editGoal(AuthUser user, long allocationId, long goalId, GoalPatch in) {
        Ctx c = load(user, allocationId, true);
        if (!"employer".equals(c.side())) throw ApiException.forbidden("Only the employer sets the weekly goals.");
        requireLive(c);
        in.validate();
        WeeklyGoal g = ownGoal(allocationId, goalId);
        if (g.getWeekStart().plusDays(6).isBefore(today())) throw ApiException.conflict("That week is over; its goals are kept as they were.");
        if (in.title() != null) {
            String title = TextNorm.clean(in.title()).trim();
            if (title.length() < 2) throw ApiException.unprocessable("title: must be 2 to 200 characters");
            g.setTitle(title);
        }
        if (in.description() != null) g.setDescription(TextNorm.clean(in.description().trim()));
        if (in.targetHours() != null) {
            int minutes = (int) Math.round(in.targetHours() * 60);
            if (minutes != g.getTargetMinutes()) {
                checkAgreedHours(c.allocation(), goals.findByAllocationIdAndWeekStartOrderByPositionAscIdAsc(allocationId, g.getWeekStart()), g.getId(), minutes);
                g.setTargetMinutes(minutes);
                g.setSource("EMPLOYER");              // the employer overruled the planner: this is what the planner learns from
            }
        }
        goals.saveAndFlush(g);
        notifications.notify(c.allocation().getEmployeeId(), "week.goal", "Weekly goal changed: " + g.getTitle(), c.problem().getTitle() + ", week of " + g.getWeekStart(), "/plans/" + allocationId);
        audit.action("week.goal.changed").actor(user).target("allocation", allocationId).detail("goal_id", g.getId()).write();
        return goalOut(g, linkedTasks(allocationId, g.getId(), c), labels(c), today());
    }

    @Transactional
    public void deleteGoal(AuthUser user, long allocationId, long goalId) {
        Ctx c = load(user, allocationId, true);
        if (!"employer".equals(c.side())) throw ApiException.forbidden("Only the employer sets the weekly goals.");
        requireLive(c);
        WeeklyGoal g = ownGoal(allocationId, goalId);
        if (tasks.findOfAllocation(allocationId).stream().anyMatch(t -> goalId == (t.getWeeklyGoalId() == null ? -1 : t.getWeeklyGoalId()) && t.getStatus() == TaskStatus.DONE)) {
            throw ApiException.conflict("Work has already been checked off against this goal, so it cannot be removed.");
        }
        goals.delete(g);
        goals.flush();
        audit.action("week.goal.deleted").actor(user).target("allocation", allocationId).detail("goal_id", goalId).write();
    }

    private WeeklyGoal ownGoal(long allocationId, long goalId) {
        WeeklyGoal g = goals.findById(goalId).orElse(null);
        if (g == null || !g.getAllocationId().equals(allocationId)) throw ApiException.notFound("Goal not found");
        return g;
    }

    private List<PlanTask> linkedTasks(long allocationId, long goalId, Ctx c) {
        if (!tasksVisible(c)) return List.of();
        return tasks.findOfAllocation(allocationId).stream().filter(t -> t.getWeeklyGoalId() != null && t.getWeeklyGoalId() == goalId).toList();
    }

    private Map<Long, String> labels(Ctx c) {
        Map<Long, String> m = new HashMap<>();
        for (ProblemRequirement r : c.problem().getRequirements()) m.put(r.getId(), r.getLabel());
        return m;
    }

    /** The week's goals together may not ask for more than the hours the employee agreed to, and no single one for more than the week holds. */
    private void checkAgreedHours(Allocation a, List<WeeklyGoal> weekGoals, Long except, int minutes) {
        int others = weekGoals.stream().filter(x -> !x.getId().equals(except)).mapToInt(WeeklyGoal::getTargetMinutes).sum();
        int agreed = agreedWeekMinutes(a);
        if (others + minutes > agreed) {
            throw ApiException.conflict("That week would hold " + PlanRules.g((others + minutes) / 60.0) + " h of goals, but this allocation is " + a.getHoursPerWeek() + " h a week and "
                + PlanRules.g(others / 60.0) + " h are already assigned.");
        }
    }

    // ----------------------------------------------------------------------------------------------- the planner: a week (employer)
    @Transactional(readOnly = true)
    public ProposalOut proposeWeek(AuthUser user, long allocationId, LocalDate requested) {
        Ctx c = load(user, allocationId, false);
        if (!"employer".equals(c.side())) throw ApiException.forbidden("Only the employer plans the weeks.");
        requireLive(c);
        Allocation a = c.allocation();
        LocalDate week = mondayOf(requested != null ? requested : (today().getDayOfWeek().getValue() > 5 ? today().plusDays(8 - today().getDayOfWeek().getValue()) : today()));
        requireWeekInside(a, week);
        List<WeeklyGoal> existing = goals.findByAllocationIdAndWeekStartOrderByPositionAscIdAsc(allocationId, week);
        int assigned = existing.stream().mapToInt(WeeklyGoal::getTargetMinutes).sum();
        int daysLeft = workdays(a, week, today()).size();
        int capacity = Math.min(agreedWeekMinutes(a) - assigned, daysLeft * PlanRules.dailyCapacityMinutes(a));
        List<PlanTask> planTasks = tasks.findOfAllocation(allocationId);
        Map<Long, WeeklyGoal> goalById = new HashMap<>();
        for (WeeklyGoal g : goals.findByAllocationIdOrderByWeekStartAscPositionAscIdAsc(allocationId)) goalById.put(g.getId(), g);
        Map<Long, Integer> doneByRequirement = new HashMap<>();
        for (PlanTask t : planTasks) {
            WeeklyGoal g = t.getWeeklyGoalId() == null ? null : goalById.get(t.getWeeklyGoalId());
            if (g != null && g.getRequirementId() != null && t.getStatus() == TaskStatus.DONE) {
                doneByRequirement.merge(g.getRequirementId(), t.getActualMinutes() != null && t.getActualMinutes() > 0 ? t.getActualMinutes() : t.getEstimatedMinutes(), Integer::sum);
            }
        }
        List<WeekPlanner.Req> reqs = requirementsOf(c.problem(), a.getEmployeeId(), doneByRequirement);
        WeekPlanner.Weights weights = WeekPlanner.learnWeights(observedGoals(c.problem().getEmployerId()));
        WeekPlanner.Calibration calibration = calibration(a.getEmployeeId());
        // A requirement that already has a goal this week is not proposed twice.
        List<WeekPlanner.Req> open = new ArrayList<>();
        for (WeekPlanner.Req r : reqs) if (existing.stream().noneMatch(g -> g.getRequirementId() != null && g.getRequirementId() == r.id())) open.add(r);
        WeekPlanner.WeekProposal p = WeekPlanner.proposeWeek(week, capacity, agreedWeekMinutes(a), c.problem().getTitle(), open, weights, calibration);
        List<ProposedGoal> out = p.goals().stream().map(g -> new ProposedGoal(g.requirementId(), g.requirement(), g.importance(), g.title(), g.description(), g.targetMinutes() / 60.0, g.rank(), g.share(), g.rationale())).toList();
        return new ProposalOut(week, p.capacityMinutes() / 60.0, out, p.leftForLater(), p.flow(), WeekPlanner.asMap(weights, calibration));
    }

    // ----------------------------------------------------------------------------------------------- the planner: the days (employee)
    @Transactional(readOnly = true)
    public TaskProposalOut proposeTasks(AuthUser user, long allocationId, LocalDate requested) {
        Ctx c = load(user, allocationId, false);
        if (!"employee".equals(c.side())) throw ApiException.forbidden("Only the employee plans their own days.");
        requireLive(c);
        Allocation a = c.allocation();
        LocalDate week = mondayOf(requested != null ? requested : today());
        requireWeekInside(a, week);
        List<WeeklyGoal> weekGoals = goals.findByAllocationIdAndWeekStartOrderByPositionAscIdAsc(allocationId, week);
        if (weekGoals.isEmpty()) throw ApiException.conflict("The employer has not set a goal for the week of " + week + " yet.");
        List<PlanTask> existing = tasks.findOfAllocation(allocationId);
        WeekPlanner.Calibration calibration = calibration(a.getEmployeeId());
        Map<LocalDate, Integer> load = new HashMap<>(PlanRules.loadByDay(existing, null));
        int cap = PlanRules.dailyCapacityMinutes(a);
        int typical = typicalTaskMinutes(a.getEmployeeId());
        Map<Long, EmployeeSkill> levels = levelsBySkill(a.getEmployeeId());
        List<ProposedTask> out = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        int unplaced = 0;
        for (WeeklyGoal g : weekGoals) {
            int already = existing.stream().filter(t -> t.getWeeklyGoalId() != null && t.getWeeklyGoalId().equals(g.getId())).mapToInt(PlanTask::getEstimatedMinutes).sum();
            int remaining = (int) Math.round(g.getTargetMinutes() - already * calibration.factor());
            if (remaining < WeekPlanner.STEP * 2) { notes.add("\"" + g.getTitle() + "\" already has tasks that cover it."); continue; }
            ProblemRequirement req = g.getRequirementId() == null ? null : c.problem().getRequirements().stream().filter(r -> r.getId().equals(g.getRequirementId())).findFirst().orElse(null);
            int level = req == null ? 0 : levelOf(req, levels, a.getEmployeeId());
            int minLevel = req == null ? 0 : req.getMinLevel();
            int gap = req == null ? 0 : Math.max(0, minLevel - level);
            List<WeekPlanner.Room> rooms = new ArrayList<>();
            for (LocalDate d : workdays(a, week, today())) rooms.add(new WeekPlanner.Room(d, Math.max(0, cap - load.getOrDefault(d, 0))));
            WeekPlanner.DayPlan plan = WeekPlanner.proposeDays(req == null ? g.getTitle() : req.getLabel(), c.problem().getTitle(), remaining, gap, level, minLevel, rooms, calibration, typical);
            for (WeekPlanner.TaskProposal t : plan.tasks()) {
                load.merge(t.date(), t.minutes(), Integer::sum);
                out.add(new ProposedTask(g.getId(), g.getTitle(), t.title(), t.description(), t.date(), t.minutes() / 60.0, t.rationale()));
            }
            unplaced += plan.unplacedMinutes();
            notes.add("\"" + g.getTitle() + "\": " + plan.note());
        }
        return new TaskProposalOut(week, out, unplaced / 60.0, notes);
    }

    // ----------------------------------------------------------------------------------------------- what the planner learns from
    private List<WeekPlanner.Req> requirementsOf(Problem p, long employeeId, Map<Long, Integer> doneByRequirement) {
        Map<Long, EmployeeSkill> levels = levelsBySkill(employeeId);
        List<WeekPlanner.Req> out = new ArrayList<>();
        for (ProblemRequirement r : p.getRequirements()) out.add(new WeekPlanner.Req(r.getId(), r.getLabel(), r.getImportance().name(), r.getMinLevel(), levelOf(r, levels, employeeId), doneByRequirement.getOrDefault(r.getId(), 0)));
        return out;
    }

    private Map<Long, EmployeeSkill> levelsBySkill(long employeeId) {
        Map<Long, EmployeeSkill> m = new HashMap<>();
        for (EmployeeSkill s : employeeSkills.findByEmployeeId(employeeId)) if (s.getSkillId() != null) m.put(s.getSkillId(), s);
        return m;
    }

    private int levelOf(ProblemRequirement r, Map<Long, EmployeeSkill> bySkill, long employeeId) {
        if (r.getSkillId() != null && bySkill.containsKey(r.getSkillId())) return bySkill.get(r.getSkillId()).getLevel();
        String key = TextNorm.compactKey(r.getLabel());
        return employeeSkills.findByEmployeeIdAndLabelKey(employeeId, key).map(EmployeeSkill::getLevel).orElse(0);
    }

    /** Mean minutes per goal by importance, over goals this employer wrote by hand (planner goals they accepted unchanged are not evidence of their preference). */
    private List<WeekPlanner.Observed> observedGoals(long employerId) {
        return jdbc.query("select r.importance, avg(g.target_minutes), count(*) from weekly_goals g join problem_requirements r on r.id = g.requirement_id "
            + "join allocations al on al.id = g.allocation_id join problems p on p.id = al.problem_id where p.employer_id = ? and g.source = 'EMPLOYER' group by r.importance",
            (rs, i) -> new WeekPlanner.Observed(rs.getString(1), rs.getDouble(2), rs.getInt(3)), employerId);
    }

    private WeekPlanner.Calibration calibration(long employeeId) {
        List<double[]> own = jdbc.query("select t.estimated_minutes, t.actual_minutes from plan_tasks t join allocations a on a.id = t.allocation_id where a.employee_id = ? and t.status = 'DONE' "
            + "and t.is_extra = FALSE and t.actual_minutes > 0 order by t.completed_at desc limit 500", (rs, i) -> new double[] {rs.getDouble(1), rs.getDouble(2)}, employeeId);
        List<double[]> everyone = jdbc.query("select estimated_minutes, actual_minutes from plan_tasks where status = 'DONE' and is_extra = FALSE and actual_minutes > 0 order by completed_at desc limit 5000",
            (rs, i) -> new double[] {rs.getDouble(1), rs.getDouble(2)});
        return WeekPlanner.calibrate(own, everyone);
    }

    /** The middle of this person's own task sizes, once there are enough of them to say; 0 means "no habit known yet". */
    private int typicalTaskMinutes(long employeeId) {
        List<Integer> sizes = jdbc.query("select t.estimated_minutes from plan_tasks t join allocations a on a.id = t.allocation_id where a.employee_id = ? and t.rationale is null and t.origin = 'EMPLOYEE' and t.is_extra = FALSE "
            + "order by t.id desc limit 200", (rs, i) -> rs.getInt(1), employeeId);
        if (sizes.size() < 5) return 0;
        List<Integer> sorted = new ArrayList<>(sizes);
        Collections.sort(sorted);
        return sorted.get(sorted.size() / 2) / WeekPlanner.STEP * WeekPlanner.STEP;
    }
}
