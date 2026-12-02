package com.intelligentallocator.web;

import com.intelligentallocator.dto.WeekDtos.GoalIn;
import com.intelligentallocator.dto.WeekDtos.GoalOut;
import com.intelligentallocator.dto.WeekDtos.GoalPatch;
import com.intelligentallocator.dto.WeekDtos.ProposalOut;
import com.intelligentallocator.dto.WeekDtos.TaskProposalOut;
import com.intelligentallocator.dto.WeekDtos.WeeksOut;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.WeeklyGoalService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Weekly goals (the employer's) and the explained proposals for a week and for its days. Access is per allocation, inside the service. */
@RestController
@RequestMapping("/api/allocations/{id}/weeks")
@RateLimit(value = "plan", perMinute = 300)
public class WeeklyGoalController {
    private final WeeklyGoalService weeks;

    public WeeklyGoalController(WeeklyGoalService weeks) { this.weeks = weeks; }

    @GetMapping
    public WeeksOut list(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return weeks.weeks(me, id); }

    @PostMapping("/propose") @PreAuthorize("hasRole('EMPLOYER')")
    public ProposalOut propose(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) { return weeks.proposeWeek(me, id, week); }

    @PostMapping("/goals") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('EMPLOYER')")
    public GoalOut add(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody GoalIn in) { return weeks.addGoal(me, id, in); }

    @PatchMapping("/goals/{goalId}") @PreAuthorize("hasRole('EMPLOYER')")
    public GoalOut edit(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long goalId, @Valid @RequestBody GoalPatch in) { return weeks.editGoal(me, id, goalId, in); }

    @DeleteMapping("/goals/{goalId}") @PreAuthorize("hasRole('EMPLOYER')")
    public Map<String, String> delete(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long goalId) {
        weeks.deleteGoal(me, id, goalId);
        return Map.of("detail", "Goal removed");
    }

    @PostMapping("/propose-tasks") @PreAuthorize("hasRole('EMPLOYEE')")
    public TaskProposalOut proposeTasks(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate week) { return weeks.proposeTasks(me, id, week); }
}
