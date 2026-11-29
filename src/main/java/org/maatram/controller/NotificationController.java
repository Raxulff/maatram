package org.maatram.controller;

import org.maatram.model.Notification;
import org.maatram.model.User;
import org.maatram.repository.NotificationRepository;
import org.maatram.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Every signed-in person reads and clears only their own notifications. */
@RestController
@RequestMapping("/api/notifications")
@PreAuthorize("isAuthenticated()")
public class NotificationController {
    private final NotificationRepository notifications;
    private final UserRepository users;
    public NotificationController(NotificationRepository notifications, UserRepository users) { this.notifications = notifications; this.users = users; }
    private User me(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(); }

    @GetMapping
    public Map<String, Object> list(Authentication auth) {
        User u = me(auth);
        return Map.of("unread", notifications.countByUserIdAndReadAtIsNull(u.getId()),
                      "items", notifications.findTop50ByUserIdOrderByIdDesc(u.getId()));
    }

    @GetMapping("/unread-count")
    public Map<String, Object> unread(Authentication auth) {
        return Map.of("unread", notifications.countByUserIdAndReadAtIsNull(me(auth).getId()));
    }

    @PostMapping("/{id}/read")
    @Transactional
    public Map<String, Object> read(Authentication auth, @PathVariable Long id) {
        Notification n = notifications.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found"));
        if (!n.getUserId().equals(me(auth).getId())) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notification not found");
        if (n.getReadAt() == null) { n.setReadAt(Instant.now()); notifications.save(n); }
        return Map.of("read", true);
    }

    @PostMapping("/read-all")
    @Transactional
    public Map<String, Object> readAll(Authentication auth) {
        List<Notification> unread = notifications.findByUserIdAndReadAtIsNull(me(auth).getId());
        Instant now = Instant.now();
        for (Notification n : unread) n.setReadAt(now);
        notifications.saveAll(unread);
        return Map.of("marked", unread.size());
    }
}
