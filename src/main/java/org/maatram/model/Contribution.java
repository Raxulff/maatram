package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "contributions")
public class Contribution {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional=false) @JoinColumn(name="student_id")
    private User student;
    @Column(nullable=false) private String title;
    @Column(length=2000) private String description;
    @Column(nullable=false) private LocalDate date;
    private Integer hours;
    private String proofUrl;
    @Enumerated(EnumType.STRING) @Column(nullable=false)
    private ContributionSource source = ContributionSource.SELF_CLAIMED;
    @Enumerated(EnumType.STRING) @Column(nullable=false)
    private ContributionStatus status = ContributionStatus.PENDING;
    @Enumerated(EnumType.STRING) @Column(nullable=false)
    private ContributionKind kind = ContributionKind.PREVIOUS;
    @Enumerated(EnumType.STRING) private ContributionCategory category = ContributionCategory.OTHER;
    private Long verifiedBy;
    private Instant verifiedAt;
    @Column(length=1000) private String verificationComment;
    @Column(length=1000) private String rejectReason;

    public Long getId() { return id; }
    public User getStudent() { return student; } public void setStudent(User student) { this.student = student; }
    public String getTitle() { return title; } public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; } public void setDescription(String description) { this.description = description; }
    public LocalDate getDate() { return date; } public void setDate(LocalDate date) { this.date = date; }
    public Integer getHours() { return hours; } public void setHours(Integer hours) { this.hours = hours; }
    public String getProofUrl() { return proofUrl; } public void setProofUrl(String proofUrl) { this.proofUrl = proofUrl; }
    public ContributionSource getSource() { return source; } public void setSource(ContributionSource source) { this.source = source; }
    public ContributionStatus getStatus() { return status; } public void setStatus(ContributionStatus status) { this.status = status; }
    public ContributionKind getKind() { return kind; } public void setKind(ContributionKind kind) { this.kind = kind; }
    public ContributionCategory getCategory() { return category; } public void setCategory(ContributionCategory c) { this.category = c == null ? ContributionCategory.OTHER : c; }
    public Long getVerifiedBy() { return verifiedBy; } public void setVerifiedBy(Long verifiedBy) { this.verifiedBy = verifiedBy; }
    public Instant getVerifiedAt() { return verifiedAt; } public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
    public String getVerificationComment() { return verificationComment; } public void setVerificationComment(String verificationComment) { this.verificationComment = verificationComment; }
    public String getRejectReason() { return rejectReason; } public void setRejectReason(String rejectReason) { this.rejectReason = rejectReason; }
}
