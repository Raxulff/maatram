package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "users")
public class User {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable=false,unique=true)
    private String email;
    @Enumerated(EnumType.STRING)
    @Column(nullable=false)
    private Role role = Role.STUDENT;
    @Column(nullable=false)
    private Instant createdAt = Instant.now();
    private String passwordHash;
    /** Set when someone registers as an official; they get no access until the Office approves. */
    @Enumerated(EnumType.STRING) private Role requestedRole;
    private String staffStatus;      // PENDING / REJECTED, null when not an official request
    private String college;          // the anchor's college
    // the official's own profile, filled in from Settings; empty until they save it
    private String officialName;
    @Column(length = 20) private String officialPhone;   // shown to the official's students so they can call
    private String studiedCollege;
    private String officialDegree;
    private String officialCourse;
    private String jobTitle;      // optional: what they do for a living, e.g. Full Stack Developer
    private String company;       // optional: where they work
    private String zone;             // the zone in-charge's zone
    /** Sign-ins from before this moment no longer work. Set when the password is reset. */
    private Instant signInsFrom;

    public User() {}
    public User(String email) { this.email = email.toLowerCase(); }
    public Long getId() { return id; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email.toLowerCase(); }
    public Role getRole() { return role; }
    public void setRole(Role role) { this.role = role; }
    public Instant getCreatedAt() { return createdAt; }
    @com.fasterxml.jackson.annotation.JsonIgnore public String getPasswordHash() { return passwordHash; }
    public void setPasswordHash(String passwordHash) { this.passwordHash = passwordHash; }
    public Role getRequestedRole() { return requestedRole; } public void setRequestedRole(Role r) { requestedRole = r; }
    public String getStaffStatus() { return staffStatus; } public void setStaffStatus(String s) { staffStatus = s; }
    public String getCollege() { return college; } public void setCollege(String c) { college = c; }
    public String getZone() { return zone; } public void setZone(String z) { zone = z; }
    public String getOfficialName() { return officialName; } public void setOfficialName(String v) { officialName = v; }
    public String getOfficialPhone() { return officialPhone; } public void setOfficialPhone(String v) { officialPhone = v; }
    public String getStudiedCollege() { return studiedCollege; } public void setStudiedCollege(String v) { studiedCollege = v; }
    public String getOfficialDegree() { return officialDegree; } public void setOfficialDegree(String v) { officialDegree = v; }
    public String getOfficialCourse() { return officialCourse; } public void setOfficialCourse(String v) { officialCourse = v; }
    public String getJobTitle() { return jobTitle; } public void setJobTitle(String v) { jobTitle = v; }
    @com.fasterxml.jackson.annotation.JsonIgnore public Instant getSignInsFrom() { return signInsFrom; } public void setSignInsFrom(Instant v) { signInsFrom = v; }
    public String getCompany() { return company; } public void setCompany(String v) { company = v; }
}
