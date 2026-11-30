package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * When a student is usually free (a weekly pattern) and the dates they are busy (exams, travel...).
 * The weekly pattern is 21 characters, '1' = free: Monday..Sunday x Morning (before 12), Afternoon (12-5 pm), Evening (after 5 pm).
 */
@Entity
@Table(name = "availability")
public class Availability {
    public static final int SLOTS = 21;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @OneToOne(optional = false) @JoinColumn(name = "user_id", unique = true) private User user;
    @Column(nullable = false, length = SLOTS) private String weekly = "0".repeat(SLOTS);
    @ElementCollection(fetch = FetchType.EAGER) @org.hibernate.annotations.Fetch(org.hibernate.annotations.FetchMode.SUBSELECT)
    @CollectionTable(name = "availability_busy", joinColumns = @JoinColumn(name = "availability_id"))
    private List<BusyPeriod> busy = new ArrayList<>();
    private Instant updatedAt;

    @Embeddable
    public static class BusyPeriod {
        @Column(name = "from_date") private LocalDate fromDate;
        @Column(name = "to_date") private LocalDate toDate;
        @Column(length = 60) private String reason;
        public BusyPeriod() {}
        public BusyPeriod(LocalDate from, LocalDate to, String reason) { this.fromDate = from; this.toDate = to; this.reason = reason; }
        public LocalDate getFromDate() { return fromDate; }
        public LocalDate getToDate() { return toDate; }
        public String getReason() { return reason; }
        public boolean covers(LocalDate d) { return !d.isBefore(fromDate) && !d.isAfter(toDate); }
    }

    public Long getId() { return id; }
    public User getUser() { return user; } public void setUser(User v) { user = v; }
    public String getWeekly() { return weekly; } public void setWeekly(String v) { weekly = v; }
    public List<BusyPeriod> getBusy() { return busy; } public void setBusy(List<BusyPeriod> v) { busy = v; }
    public Instant getUpdatedAt() { return updatedAt; } public void setUpdatedAt(Instant v) { updatedAt = v; }
    public boolean freeAt(int slot) { return weekly != null && slot >= 0 && slot < weekly.length() && weekly.charAt(slot) == '1'; }
    public BusyPeriod busyOn(LocalDate d) { for (BusyPeriod b : busy) if (b.covers(d)) return b; return null; }
}
