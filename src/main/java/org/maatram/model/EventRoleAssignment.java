package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "event_roles", uniqueConstraints = @UniqueConstraint(columnNames = {"event_id", "user_id", "role"}))
public class EventRoleAssignment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "event_id") private Event event;
    @ManyToOne(optional = false) @JoinColumn(name = "user_id") private User user;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private EventRoleType role;
    private Long assignedBy;
    private Instant assignedAt = Instant.now();

    public EventRoleAssignment() {}
    public EventRoleAssignment(Event event, User user, EventRoleType role, Long assignedBy) {
        this.event = event; this.user = user; this.role = role; this.assignedBy = assignedBy;
    }
    public Long getId() { return id; }
    public Event getEvent() { return event; }
    public User getUser() { return user; }
    public EventRoleType getRole() { return role; }
    public Long getAssignedBy() { return assignedBy; }
    public Instant getAssignedAt() { return assignedAt; }
}
