package com.intelligentallocator.web;

import com.intelligentallocator.blueprint.Blueprint;
import com.intelligentallocator.dto.ProblemDtos.ProblemIn;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.BlueprintService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The step-by-step project blueprint with recommended hours. Employer area (see SecurityConfig: /api/problems/** is employer-only). */
@RestController
@RequestMapping("/api/problems")
public class BlueprintController {
    private final BlueprintService blueprints;

    public BlueprintController(BlueprintService blueprints) { this.blueprints = blueprints; }

    @PostMapping("/blueprint-preview") @RateLimit(value = "match", perMinute = 60)
    public Blueprint preview(@Valid @RequestBody ProblemIn in) { return blueprints.preview(in); }

    @GetMapping("/{id}/blueprint")
    public Blueprint get(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return blueprints.forEmployer(me, id); }
}
