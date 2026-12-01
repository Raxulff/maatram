package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "applications", uniqueConstraints = @UniqueConstraint(columnNames = {"event_id", "student_id"}))
public class EventApplication {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "event_id")
    private Event event;
    @ManyToOne(optional = false) @JoinColumn(name = "student_id")
    private User student;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private ApplicationResponse response;
    @Column(nullable = false) private Instant appliedAt = Instant.now();
    private Integer priorityRank;
    @Enumerated(EnumType.STRING) private Eagerness eagerness;
    /** How many times the student changed their answer after the first one (max EventService.MAX_EDITS). */
    private Integer editCount;
    /** Entered by the "join automatically" switch rather than by the student pressing Accept. */
    private Boolean autoJoined;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private ApplicationStatus status = ApplicationStatus.APPLIED;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private ApplicationSource source = ApplicationSource.ALGORITHM;
    /** Seat confirmation: a selected student must confirm by this time or the seat goes to the next student. Null = no confirmation needed (older rows). */
    private Instant confirmBy;
    private Instant confirmedAt;
    /** When the "confirm your seat" reminder was sent. */
    private Instant remindedAt;
    /** When the day-before reminder was sent. */
    private Instant dayBeforeAt;
    /** The student gave up the seat less than 24 hours before the start. Counts against them like half a no-show. */
    private Boolean lateDrop;
    /** When the seat was given away automatically because it was not confirmed in time. */
    private Instant releasedAt;

    public Long getId() { return id; }
    public Event getEvent() { return event; } public void setEvent(Event v) { event = v; }
    public User getStudent() { return student; } public void setStudent(User v) { student = v; }
    public ApplicationResponse getResponse() { return response; } public void setResponse(ApplicationResponse v) { response = v; }
    public Instant getAppliedAt() { return appliedAt; } public void setAppliedAt(Instant v) { appliedAt = v; }
    public Eagerness getEagerness() { return eagerness; } public void setEagerness(Eagerness v) { eagerness = v; }
    public boolean isAutoJoined() { return Boolean.TRUE.equals(autoJoined); } public void setAutoJoined(boolean v) { autoJoined = v; }
    public int getEditCount() { return editCount == null ? 0 : editCount; } public void setEditCount(int v) { editCount = v; }
    public Integer getPriorityRank() { return priorityRank; } public void setPriorityRank(Integer v) { priorityRank = v; }
    public ApplicationStatus getStatus() { return status; } public void setStatus(ApplicationStatus v) { status = v; }
    public Instant getConfirmBy() { return confirmBy; } public void setConfirmBy(Instant v) { confirmBy = v; }
    public Instant getConfirmedAt() { return confirmedAt; } public void setConfirmedAt(Instant v) { confirmedAt = v; }
    public Instant getRemindedAt() { return remindedAt; } public void setRemindedAt(Instant v) { remindedAt = v; }
    public Instant getDayBeforeAt() { return dayBeforeAt; } public void setDayBeforeAt(Instant v) { dayBeforeAt = v; }
    public boolean isLateDrop() { return Boolean.TRUE.equals(lateDrop); } public void setLateDrop(boolean v) { lateDrop = v; }
    public Instant getReleasedAt() { return releasedAt; } public void setReleasedAt(Instant v) { releasedAt = v; }
    /** A selected seat that is confirmed, or that never needed confirming (no deadline set). */
    public boolean isConfirmed() { return status == ApplicationStatus.SELECTED && (confirmedAt != null || confirmBy == null); }
    /** Selected, with a confirmation deadline, not confirmed yet. */
    public boolean isAwaitingConfirm() { return status == ApplicationStatus.SELECTED && confirmedAt == null && confirmBy != null; }
    public ApplicationSource getSource() { return source; } public void setSource(ApplicationSource v) { source = v; }
}
