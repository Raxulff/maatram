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
    public ApplicationSource getSource() { return source; } public void setSource(ApplicationSource v) { source = v; }
}
