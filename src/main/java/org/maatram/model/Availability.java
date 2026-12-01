package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

/** The days a student has ticked as free in the coming weeks. A day that is not ticked means "not free". */
@Entity
@Table(name = "availability")
public class Availability {
    /** Students plan this many days ahead, starting today. */
    public static final int DAYS = 30;

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @OneToOne(optional = false) @JoinColumn(name = "user_id", unique = true) private User user;
    @ElementCollection(fetch = FetchType.EAGER) @org.hibernate.annotations.Fetch(org.hibernate.annotations.FetchMode.SUBSELECT)
    @CollectionTable(name = "availability_dates", joinColumns = @JoinColumn(name = "availability_id"))
    @Column(name = "free_date", nullable = false)
    private Set<LocalDate> dates = new HashSet<>();
    private Instant updatedAt;
    /** Where the student lives (a picked area or their phone location) and how far they can travel for an event. */
    @Column(length = 120) private String homeArea;
    private Double homeLat;
    private Double homeLng;
    private Integer travelKm;
    /** "Where I am now" (current location), used for a few days, e.g. when away from home. */
    private Double nowLat;
    private Double nowLng;
    private Instant nowAt;
    /** "Join automatically": enter every open event on a free day within range. */
    private Boolean autoJoin;
    @Enumerated(EnumType.STRING) private Eagerness autoEagerness;
    /** Weekdays the student is always free, e.g. "SATURDAY,SUNDAY". Null or empty = none. */
    @Column(length = 60) private String repeatDays;
    /** When the weekly "tick your free days" nudge was last sent. */
    private Instant lastNudgeAt;

    public Long getId() { return id; }
    public User getUser() { return user; } public void setUser(User v) { user = v; }
    public Set<LocalDate> getDates() { return dates; } public void setDates(Set<LocalDate> v) { dates = v; }
    public Instant getUpdatedAt() { return updatedAt; } public void setUpdatedAt(Instant v) { updatedAt = v; }
    public String getHomeArea() { return homeArea; } public void setHomeArea(String v) { homeArea = v; }
    public Double getHomeLat() { return homeLat; } public void setHomeLat(Double v) { homeLat = v; }
    public Double getHomeLng() { return homeLng; } public void setHomeLng(Double v) { homeLng = v; }
    public Integer getTravelKm() { return travelKm; } public void setTravelKm(Integer v) { travelKm = v; }
    public Double getNowLat() { return nowLat; } public void setNowLat(Double v) { nowLat = v; }
    public Double getNowLng() { return nowLng; } public void setNowLng(Double v) { nowLng = v; }
    public Instant getNowAt() { return nowAt; } public void setNowAt(Instant v) { nowAt = v; }
    public Boolean getAutoJoin() { return autoJoin; } public void setAutoJoin(Boolean v) { autoJoin = v; }
    public Eagerness getAutoEagerness() { return autoEagerness; } public void setAutoEagerness(Eagerness v) { autoEagerness = v; }
    public String getRepeatDays() { return repeatDays; } public void setRepeatDays(String v) { repeatDays = v; }
    public Instant getLastNudgeAt() { return lastNudgeAt; } public void setLastNudgeAt(Instant v) { lastNudgeAt = v; }
    /** The repeating weekdays, in week order. */
    public java.util.Set<java.time.DayOfWeek> repeat() {
        java.util.Set<java.time.DayOfWeek> out = java.util.EnumSet.noneOf(java.time.DayOfWeek.class);
        if (repeatDays == null) return out;
        for (String s : repeatDays.split(",")) {
            try { if (!s.isBlank()) out.add(java.time.DayOfWeek.valueOf(s.trim().toUpperCase())); } catch (IllegalArgumentException ignored) { }
        }
        return out;
    }
    public void setRepeat(java.util.Collection<java.time.DayOfWeek> days) {
        java.util.Set<java.time.DayOfWeek> sorted = java.util.EnumSet.noneOf(java.time.DayOfWeek.class);
        if (days != null) sorted.addAll(days);
        repeatDays = sorted.isEmpty() ? null : String.join(",", sorted.stream().map(Enum::name).toList());
    }
    /** A travel range of 0 means "no limit": any distance is fine. */
    public boolean anywhere() { return travelKm != null && travelKm == 0; }
    public boolean hasHome() { return homeLat != null && homeLng != null; }
    /** "Where I am now" counts for 3 days after it was shared. */
    public boolean nowFresh() { return nowLat != null && nowLng != null && nowAt != null && nowAt.isAfter(Instant.now().minus(java.time.Duration.ofDays(3))); }
    /** Free on a ticked date, or on one of the repeating weekdays. */
    public boolean freeOn(LocalDate d) { return dates.contains(d) || (repeatDays != null && repeat().contains(d.getDayOfWeek())); }
    /** Has the student ticked any day from today on, or chosen repeating weekdays? Without that we do not know when they are free. */
    public boolean hasUpcoming(LocalDate today) {
        if (!repeat().isEmpty()) return true;
        for (LocalDate d : dates) if (!d.isBefore(today)) return true;
        return false;
    }
    /** How many days from today (inclusive) for the next n days the student is free. */
    public int freeDaysAhead(LocalDate today, int n) { int c = 0; for (int i = 0; i < n; i++) if (freeOn(today.plusDays(i))) c++; return c; }
}
