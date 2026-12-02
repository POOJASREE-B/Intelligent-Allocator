package com.intelligentallocator.web;

import com.intelligentallocator.service.AnalyticsService;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Aggregate workforce analytics. Employers and administrators only; no personal data in any response. */
@RestController
@RequestMapping("/api/analytics")
@PreAuthorize("hasAnyRole('EMPLOYER','ADMIN')")
@RateLimit(value = "analytics", perMinute = 60)
public class AnalyticsController {
    private final AnalyticsService analytics;

    public AnalyticsController(AnalyticsService analytics) { this.analytics = analytics; }

    @GetMapping("/utilization")
    public Map<String, Object> utilisation(@RequestParam(defaultValue = "8") int weeks) { return analytics.utilisation(Q.range("weeks", weeks, 1, 26)); }

    @GetMapping("/skills-gap")
    public Map<String, Object> skillsGap(@RequestParam(defaultValue = "20") int limit) { return analytics.skillsGap(Q.range("limit", limit, 1, 100)); }
}
