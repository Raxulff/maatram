package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Entity defined now because allocation reads attendance history; marking logic arrives in P5. */
@Entity
@Table(name = "attendance", uniqueConstraints = @UniqueConstraint(columnNames = {"event_id", "student_id"}))
public class Attendance {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "event_id")
    private Event event;
    @ManyToOne(optional = false) @JoinColumn(name = "student_id")
    private User student;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private AttendanceStatus status;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private AttendanceMethod method;
    private Long markedBy;
    @Column(nullable = false) private Instant markedAt = Instant.now();
    @Column(length = 1000) private String editReason;
    /** Entry and exit at the venue. Only students with both get the event counted. */
    private Instant checkInAt;
    private Instant checkOutAt;

    public Long getId() { return id; }
    public Event getEvent() { return event; } public void setEvent(Event v) { event = v; }
    public User getStudent() { return student; } public void setStudent(User v) { student = v; }
    public AttendanceStatus getStatus() { return status; } public void setStatus(AttendanceStatus v) { status = v; }
    public AttendanceMethod getMethod() { return method; } public void setMethod(AttendanceMethod v) { method = v; }
    public Long getMarkedBy() { return markedBy; } public void setMarkedBy(Long v) { markedBy = v; }
    public Instant getMarkedAt() { return markedAt; } public void setMarkedAt(Instant v) { markedAt = v; }
    public String getEditReason() { return editReason; } public void setEditReason(String v) { editReason = v; }
    public Instant getCheckInAt() { return checkInAt; } public void setCheckInAt(Instant v) { checkInAt = v; }
    public Instant getCheckOutAt() { return checkOutAt; } public void setCheckOutAt(Instant v) { checkOutAt = v; }
    /** Counted as volunteering: present, with both entry and exit recorded. */
    public boolean completed() { return status == AttendanceStatus.PRESENT && checkOutAt != null; }
}
