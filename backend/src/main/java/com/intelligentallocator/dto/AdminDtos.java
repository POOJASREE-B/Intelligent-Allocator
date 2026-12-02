package com.intelligentallocator.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.intelligentallocator.domain.Role;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public final class AdminDtos {
    private AdminDtos() {}

    public record AdminUserOut(long id, String email, String fullName, Role role, String company, @JsonProperty("is_active") boolean isActive, LocalDateTime createdAt,
                               LocalDateTime lastLoginAt, boolean twoFactor) {}
    public record AdminUserPage(List<AdminUserOut> items, long total, int page, int size) {}

    public record AuditOut(long id, LocalDateTime createdAt, Long actorId, String actorEmail, String actorRole, String action, String outcome,
                           String targetType, Long targetId, String ip, String requestId, Map<String, Object> detail) {}
    public record AuditPage(List<AuditOut> items, long total, int page, int size) {}

    public record NotificationOut(long id, String kind, String title, String body, String link, LocalDateTime createdAt, boolean read) {}
    public record NotificationList(long unread, List<NotificationOut> items) {}
}
