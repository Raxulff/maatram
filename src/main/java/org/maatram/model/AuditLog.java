package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="audit_log")
public class AuditLog {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    private Long actorId;
    private String action;
    private String entity;
    private Long entityId;
    @Column(length=4000) private String beforeState;
    @Column(length=4000) private String afterState;
    @Column(length=2000) private String reason;
    private Instant at = Instant.now();
    public AuditLog() {}
    public AuditLog(Long actorId, String action, String entity, Long entityId, String beforeState, String afterState, String reason) {
        this.actorId=actorId; this.action=action; this.entity=entity; this.entityId=entityId;
        this.beforeState=beforeState; this.afterState=afterState; this.reason=reason;
    }
    public Long getId() { return id; }
    public Long getActorId() { return actorId; }
    public String getAction() { return action; }
    public String getEntity() { return entity; }
    public Long getEntityId() { return entityId; }
    public String getBeforeState() { return beforeState; }
    public String getAfterState() { return afterState; }
    public String getReason() { return reason; }
    public Instant getAt() { return at; }
}
