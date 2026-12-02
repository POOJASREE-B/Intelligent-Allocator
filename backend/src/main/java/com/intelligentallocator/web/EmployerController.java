package com.intelligentallocator.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.dto.ProblemDtos.AllocationCreate;
import com.intelligentallocator.dto.ProblemDtos.AllocationOut;
import com.intelligentallocator.dto.ProblemDtos.EmployerSummaryOut;
import com.intelligentallocator.dto.ProblemDtos.MatchesOut;
import com.intelligentallocator.dto.ProblemDtos.PreviewIn;
import com.intelligentallocator.dto.ProblemDtos.ProblemIn;
import com.intelligentallocator.dto.ProblemDtos.ProblemOut;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.AllocationService;
import com.intelligentallocator.service.ProblemService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Problems (projects an employer needs people for), ranked candidates, and the allocation workflow. */
@RestController
@RequestMapping("/api")
@PreAuthorize("hasRole('EMPLOYER')")
public class EmployerController {
    private final ProblemService problems;
    private final AllocationService allocations;

    public EmployerController(ProblemService problems, AllocationService allocations) {
        this.problems = problems;
        this.allocations = allocations;
    }

    // ------------------------------------------------------------------------------------------------ problems
    @PostMapping("/problems") @ResponseStatus(HttpStatus.CREATED)
    public ProblemOut create(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody ProblemIn in) { in.validate(); return problems.create(me, in); }

    @GetMapping("/problems")
    public List<ProblemOut> list(@AuthenticationPrincipal AuthUser me) { return problems.list(me); }

    @GetMapping("/problems/{id}")
    public ProblemOut get(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return problems.get(me, id); }

    @PutMapping("/problems/{id}")
    public ProblemOut update(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestBody JsonNode body) { return problems.update(me, id, PartialBody.of(body)); }

    @DeleteMapping("/problems/{id}")
    public MessageOut delete(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return problems.delete(me, id); }

    // ------------------------------------------------------------------------------------------------ ranked candidates
    @PostMapping("/matching/preview") @RateLimit(value = "match", perMinute = 60)
    public MatchesOut preview(@AuthenticationPrincipal AuthUser me, @Valid @RequestBody PreviewIn in) { in.asProblem().validate(); return problems.preview(me, in); }

    @GetMapping("/problems/{id}/matches") @RateLimit(value = "match", perMinute = 60)
    public MatchesOut matches(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestParam(defaultValue = "20") int limit,
                              @RequestParam(name = "include_unavailable", defaultValue = "false") boolean includeUnavailable) {
        return problems.matches(me, id, Q.range("limit", limit, 1, 100), includeUnavailable);
    }

    // ------------------------------------------------------------------------------------------------ allocation workflow
    @PostMapping("/problems/{id}/allocations") @ResponseStatus(HttpStatus.CREATED)
    public AllocationOut allocate(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @Valid @RequestBody AllocationCreate in) {
        in.validate();
        return allocations.create(me, id, in);
    }

    @GetMapping("/problems/{id}/allocations")
    public List<AllocationOut> ofProblem(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return allocations.ofProblem(me, id); }

    @GetMapping("/allocations")
    public List<AllocationOut> all(@AuthenticationPrincipal AuthUser me) { return allocations.ofEmployer(me); }

    @PostMapping("/allocations/{id}/cancel")
    public AllocationOut cancel(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return allocations.cancel(me, id); }

    @PostMapping("/allocations/{id}/complete")
    public AllocationOut complete(@AuthenticationPrincipal AuthUser me, @PathVariable long id, @RequestParam(defaultValue = "false") boolean force) { return allocations.complete(me, id, force); }

    @GetMapping("/employer/summary")
    public EmployerSummaryOut summary(@AuthenticationPrincipal AuthUser me) { return allocations.employerSummary(me); }
}
