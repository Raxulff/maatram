package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "notifications", indexes = { @Index(name = "idx_notifications_user", columnList = "user_id"), @Index(name = "idx_notifications_event", columnList = "event_id") })
@EntityListeners(org.maatram.service.NotificationPushListener.class)   // every saved notification also goes out as a phone alert
public class Notification {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long userId;
    @Column(nullable = false) private String type;
    private Long eventId;
    @Column(length = 1000, nullable = false) private String message;
    @Column(nullable = false) private Instant createdAt = Instant.now();
    private Instant readAt;

    public Notification() {}
    public Notification(Long userId, String type, Long eventId, String message) {
        this.userId = userId; this.type = type; this.eventId = eventId; this.message = message;
    }
    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public String getType() { return type; }
    public Long getEventId() { return eventId; }
    public String getMessage() { return message; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReadAt() { return readAt; } public void setReadAt(Instant v) { readAt = v; }
}
