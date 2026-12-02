package com.intelligentallocator.web;

import com.intelligentallocator.domain.Role;
import com.intelligentallocator.dto.AdminDtos.AdminUserPage;
import com.intelligentallocator.dto.AdminDtos.AuditPage;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.AdminService;
import com.intelligentallocator.service.RankerModelService;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RateLimit(value = "admin", perMinute = 120)
public class AdminController {
    private final AdminService admin;
    private final RankerModelService rankerModels;

    public AdminController(AdminService admin, RankerModelService rankerModels) {
        this.admin = admin;
        this.rankerModels = rankerModels;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() { return admin.summary(); }

    @GetMapping("/users")
    public AdminUserPage users(@RequestParam(required = false) String q, @RequestParam(required = false) Role role, @RequestParam(required = false) Boolean active,
                               @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "25") int size) {
        Q.maxLen("q", q, 100);
        return admin.users(q, role, active, Q.range("page", page, 1, 100000), Q.range("size", size, 1, 100));
    }

    @PostMapping("/users/{id}/deactivate")
    public MessageOut deactivate(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return admin.deactivate(me, id); }

    @PostMapping("/users/{id}/reactivate")
    public MessageOut reactivate(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return admin.reactivate(me, id); }

    @PostMapping("/users/{id}/reset-two-factor")
    public MessageOut resetTwoFactor(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return admin.resetTwoFactor(me, id); }

    @GetMapping("/audit")
    public AuditPage audit(@RequestParam(required = false) String action, @RequestParam(required = false) String outcome, @RequestParam(required = false) String actor,
                           @RequestParam(defaultValue = "1") int page, @RequestParam(defaultValue = "50") int size) {
        Q.maxLen("action", action, 60);
        Q.maxLen("actor", actor, 100);
        if (outcome != null && !outcome.matches("ok|denied|failed")) throw ApiException.unprocessable("outcome: must be ok, denied or failed");
        return admin.audit(action, outcome, actor, Q.range("page", page, 1, 100000), Q.range("size", size, 1, 200));
    }

    /** Where the learned ranking layer stands: how many decisions exist, and whether the last model was adopted (with the evidence). */
    @GetMapping("/ranker")
    public Map<String, Object> rankerStatus() { return rankerModels.learningStatus(); }

    /** Fits the learned layer now from accept / decline outcomes. It also happens automatically every few new decisions. */
    @PostMapping("/ranker/train")
    @RateLimit(value = "ranker-train", perMinute = 6)
    public Map<String, Object> trainRanker(@AuthenticationPrincipal AuthUser me) { return rankerModels.train(me); }
}
