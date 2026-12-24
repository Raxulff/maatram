package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "student_profiles")
public class StudentProfile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @OneToOne(optional=false) @JoinColumn(name="user_id", unique=true)
    private User user;
    @Column(nullable=false) private String name;
    @Column(nullable=false) private String college;
    @Column(nullable=false) private String branch;
    @Column(nullable=false) private String degree;
    @Column(name="study_year") private Integer year;
    @Enumerated(EnumType.STRING) private VerificationMode verificationMode;
    @Enumerated(EnumType.STRING) private VolunteeringType volunteeringType;
    @Column(length=2000) private String volunteeringDetails;
    @Column(length=2000) private String welfareNote;
    @Column(length=20) private String phone;
    private java.time.Instant lastEditedAt;
    private Boolean spoc;
    private Integer batchStart;
    private Integer batchEnd;
    @Enumerated(EnumType.STRING) @Column(nullable=false)
    private ProfileStatus status = ProfileStatus.PENDING;
    private Long verifiedBy;
    /** Why the anchor sent the profile back; empty again once the student has corrected it. */
    @Column(length=500) private String rejectReason;
    private Instant verifiedAt;

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getName() { return name; } public void setName(String name) { this.name = name; }
    public String getCollege() { return college; } public void setCollege(String college) { this.college = college; }
    public String getBranch() { return branch; } public void setBranch(String branch) { this.branch = branch; }
    public String getDegree() { return degree; } public void setDegree(String degree) { this.degree = degree; }
    public Integer getYear() { return year; } public void setYear(Integer year) { this.year = year; }
    public VerificationMode getVerificationMode() { return verificationMode; } public void setVerificationMode(VerificationMode v) { this.verificationMode = v; }
    @com.fasterxml.jackson.annotation.JsonIgnore public String getWelfareNote() { return welfareNote; } public void setWelfareNote(String n) { this.welfareNote = n; }
    public VolunteeringType getVolunteeringType() { return volunteeringType; } public void setVolunteeringType(VolunteeringType t) { this.volunteeringType = t; }
    public String getVolunteeringDetails() { return volunteeringDetails; } public void setVolunteeringDetails(String d) { this.volunteeringDetails = d; }
    public String getPhone() { return phone; } public void setPhone(String v) { this.phone = v; }
    public java.time.Instant getLastEditedAt() { return lastEditedAt; } public void setLastEditedAt(java.time.Instant v) { this.lastEditedAt = v; }
    public boolean isSpoc() { return Boolean.TRUE.equals(spoc); } public void setSpoc(boolean v) { this.spoc = v; }
    public Integer getBatchStart() { return batchStart; } public void setBatchStart(Integer v) { this.batchStart = v; }
    public Integer getBatchEnd() { return batchEnd; } public void setBatchEnd(Integer v) { this.batchEnd = v; }
    public ProfileStatus getStatus() { return status; } public void setStatus(ProfileStatus status) { this.status = status; }
    public String getRejectReason() { return rejectReason; } public void setRejectReason(String v) { rejectReason = v == null || v.length() <= 500 ? v : v.substring(0, 500); }
    public Long getVerifiedBy() { return verifiedBy; } public void setVerifiedBy(Long verifiedBy) { this.verifiedBy = verifiedBy; }
    public Instant getVerifiedAt() { return verifiedAt; } public void setVerifiedAt(Instant verifiedAt) { this.verifiedAt = verifiedAt; }
}
