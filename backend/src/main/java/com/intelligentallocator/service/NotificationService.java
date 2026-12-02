package com.intelligentallocator.service;

import com.intelligentallocator.domain.Notification;
import com.intelligentallocator.dto.AdminDtos.NotificationList;
import com.intelligentallocator.dto.AdminDtos.NotificationOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.NotificationRepository;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The bell. {@link #notify} only adds a row to the caller's transaction: the event and its notification are saved together or not at all. */
@Service
public class NotificationService {
    private final NotificationRepository repo;

    public NotificationService(NotificationRepository repo) { this.repo = repo; }

    public void notify(Long userId, String kind, String title, String body, String link) {
        Notification n = new Notification();
        n.setUserId(userId);
        n.setKind(kind);
        n.setTitle(title.length() > 200 ? title.substring(0, 200) : title);
        n.setBody(body == null ? null : body.length() > 500 ? body.substring(0, 500) : body);
        n.setLink(link);
        repo.save(n);
    }

    @Transactional(readOnly = true)
    public NotificationList listMine(Long userId, int limit) {
        long unread = repo.countByUserIdAndReadAtIsNull(userId);
        List<NotificationOut> items = repo.latest(userId, PageRequest.of(0, limit)).stream().map(this::toOut).toList();
        return new NotificationList(unread, items);
    }

    @Transactional
    public NotificationList readAll(Long userId) {
        repo.markAllRead(userId, LocalDateTime.now(ZoneOffset.UTC));
        return listMine(userId, 30);
    }

    @Transactional
    public NotificationOut readOne(Long userId, Long id) {
        Notification n = repo.findById(id).filter(x -> x.getUserId().equals(userId)).orElseThrow(() -> ApiException.notFound("Notification not found"));
        if (n.getReadAt() == null) n.setReadAt(LocalDateTime.now(ZoneOffset.UTC));
        return toOut(n);
    }

    private NotificationOut toOut(Notification n) {
        return new NotificationOut(n.getId(), n.getKind(), n.getTitle(), n.getBody(), n.getLink(), n.getCreatedAt(), n.getReadAt() != null);
    }
}
