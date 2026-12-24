package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

/** Was this student there? One line per student and volunteering: present or absent. */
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
    /** When they were marked. One mark is the whole visit, so both times are the same (older lines had an entry and an exit). */
    private Instant checkInAt;
    private Instant checkOutAt;
    /** The phone was this far from the venue when it scanned the QR. Only kept when far, for the in-charge to look at. */
    private Integer farKm;
    /** The number on the student's certificate; made when it is opened for the first time. Anybody can check it. */
    @Column(length = 16, unique = true) private String certificate;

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
    public Integer getFarKm() { return farKm; } public void setFarKm(Integer v) { farKm = v; }
    @com.fasterxml.jackson.annotation.JsonIgnore public String getCertificate() { return certificate; } public void setCertificate(String v) { certificate = v; }
    /** Counted as volunteering. One scan is enough. */
    public boolean completed() { return status == AttendanceStatus.PRESENT; }
}
