package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

/** One phone or browser that turned on alerts. The endpoint is unique: signing in as someone else moves it to them. */
@Entity
@Table(name = "push_subscriptions")
public class PushSubscription {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private Long userId;
    @Column(nullable = false, unique = true, length = 700) private String endpoint;
    @Column(nullable = false, length = 200) private String p256dh;
    @Column(nullable = false, length = 100) private String auth;
    @Column(nullable = false) private Instant createdAt = Instant.now();

    public PushSubscription() {}
    public Long getId() { return id; }
    public Long getUserId() { return userId; } public void setUserId(Long v) { userId = v; }
    public String getEndpoint() { return endpoint; } public void setEndpoint(String v) { endpoint = v; }
    public String getP256dh() { return p256dh; } public void setP256dh(String v) { p256dh = v; }
    public String getAuth() { return auth; } public void setAuth(String v) { auth = v; }
    public Instant getCreatedAt() { return createdAt; } public void setCreatedAt(Instant v) { createdAt = v; }
}
