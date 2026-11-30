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
    /** College year the work was done in (year-wise physical / tele-verification entries). */
    @Column(name = "work_year") private Integer year;
    @Column(length = 120) private String place;
    /** How many verifications (physical) or calls (tele). */
    @Column(name = "work_count") private Integer count;
    /** When in that year, e.g. "June to August" (tele-verification). */
    @Column(length = 120) private String period;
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
    public Integer getYear() { return year; } public void setYear(Integer v) { year = v; }
    public String getPlace() { return place; } public void setPlace(String v) { place = v; }
    public Integer getCount() { return count; } public void setCount(Integer v) { count = v; }
    public String getPeriod() { return period; } public void setPeriod(String v) { period = v; }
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
