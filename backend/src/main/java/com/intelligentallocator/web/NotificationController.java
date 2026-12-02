package com.intelligentallocator.web;

import com.intelligentallocator.dto.AdminDtos.NotificationList;
import com.intelligentallocator.dto.AdminDtos.NotificationOut;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.service.NotificationService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The bell: a person's own notifications, newest first. Nobody can read or mark anyone else's. */
@RestController
@RequestMapping("/api/notifications")
@RateLimit(value = "notifications", perMinute = 240)
public class NotificationController {
    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) { this.notifications = notifications; }

    @GetMapping
    public NotificationList list(@AuthenticationPrincipal AuthUser me, @RequestParam(defaultValue = "30") int limit) {
        return notifications.listMine(me.id(), Q.range("limit", limit, 1, 100));
    }

    @PostMapping("/read-all")
    public NotificationList readAll(@AuthenticationPrincipal AuthUser me) { return notifications.readAll(me.id()); }

    @PostMapping("/{id}/read")
    public NotificationOut readOne(@AuthenticationPrincipal AuthUser me, @PathVariable long id) { return notifications.readOne(me.id(), id); }
}
