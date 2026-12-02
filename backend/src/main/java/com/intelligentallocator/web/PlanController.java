package com.intelligentallocator.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.dto.PlanDtos.CheckInIn;
import com.intelligentallocator.dto.PlanDtos.CommentIn;
import com.intelligentallocator.dto.PlanDtos.CommentOut;
import com.intelligentallocator.dto.PlanDtos.ExtraWorkIn;
import com.intelligentallocator.dto.PlanDtos.PlanOut;
import com.intelligentallocator.dto.PlanDtos.PlanOverviewOut;
import com.intelligentallocator.dto.PlanDtos.PlannerOut;
import com.intelligentallocator.dto.PlanDtos.ReviewIn;
import com.intelligentallocator.dto.PlanDtos.TaskIn;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.PlanService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

/**
 * Project tracking. Accepting an allocation drafts the plan automatically; the employer may change it directly, the employee reshapes it (the employer approves again), checks tasks off and logs extra work. Access is decided
 * per allocation inside the service (the two people on it and nobody else); the role annotations below only guard the role-specific views.
 */
@RestController
@RequestMapping("/api")
@RateLimit(value = "plan", perMinute = 300)
public class PlanController {
    private final PlanService plans;

    public PlanController(PlanService plans) { this.plans = plans; }

    @GetMapping("/allocations/{id}/plan")
    public PlanOut get(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return plans.get(me, id); }

    @GetMapping("/allocations/{id}/plan/history")
    public java.util.List<com.intelligentallocator.dto.PlanDtos.PlanEventOut> history(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return plans.history(me, id); }

    @PostMapping("/allocations/{id}/plan/tasks") @ResponseStatus(HttpStatus.CREATED)
    public PlanOut addTask(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody TaskIn in) { return plans.addTask(me, id, in); }

    @PatchMapping("/allocations/{id}/plan/tasks/{taskId}")
    public PlanOut editTask(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long taskId, @RequestBody JsonNode body) {
        return plans.editTask(me, id, taskId, PartialBody.of(body));
    }

    @DeleteMapping("/allocations/{id}/plan/tasks/{taskId}")
    public PlanOut deleteTask(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long taskId) { return plans.deleteTask(me, id, taskId); }

    @PostMapping("/allocations/{id}/plan/schedule")
    public PlanOut schedule(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return plans.schedule(me, id); }

    @PostMapping("/allocations/{id}/plan/extra") @ResponseStatus(HttpStatus.CREATED) @PreAuthorize("hasRole('EMPLOYEE')")
    public PlanOut extra(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody ExtraWorkIn in) { return plans.addExtraWork(me, id, in); }

    @PostMapping("/allocations/{id}/plan/submit")
    public PlanOut submit(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return plans.submit(me, id); }

    @PostMapping("/allocations/{id}/plan/review") @PreAuthorize("hasRole('EMPLOYER')")
    public PlanOut review(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody ReviewIn in) { return plans.review(me, id, in); }

    @PostMapping("/allocations/{id}/plan/tasks/{taskId}/check-in")
    public PlanOut checkIn(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long taskId, @Valid @RequestBody CheckInIn in) {
        return plans.checkIn(me, id, taskId, in);
    }

    @GetMapping("/me/planner") @PreAuthorize("hasRole('EMPLOYEE')")
    public PlannerOut planner(@AuthenticationPrincipal AuthUser me, @RequestParam(defaultValue = "7") int days) { return plans.planner(me, Q.range("days", days, 1, 31)); }

    @GetMapping("/plans/overview") @PreAuthorize("hasRole('EMPLOYER')")
    public PlanOverviewOut overview(@AuthenticationPrincipal AuthUser me) { return plans.overview(me); }

    @GetMapping("/allocations/{id}/plan/export.csv")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal AuthUser me, @PathVariable long id) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv; charset=utf-8"))
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"plan-" + id + ".csv\"").body(plans.exportCsv(me, id));
    }

    @GetMapping("/allocations/{id}/plan/tasks/{taskId}/comments")
    public List<CommentOut> comments(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long taskId) { return plans.listComments(me, id, taskId); }

    @PostMapping("/allocations/{id}/plan/tasks/{taskId}/comments") @ResponseStatus(HttpStatus.CREATED)
    public List<CommentOut> addComment(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @PathVariable long taskId, @Valid @RequestBody CommentIn in) {
        return plans.addComment(me, id, taskId, in);
    }
}
