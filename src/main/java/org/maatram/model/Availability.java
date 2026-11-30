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

    public Long getId() { return id; }
    public User getUser() { return user; } public void setUser(User v) { user = v; }
    public Set<LocalDate> getDates() { return dates; } public void setDates(Set<LocalDate> v) { dates = v; }
    public Instant getUpdatedAt() { return updatedAt; } public void setUpdatedAt(Instant v) { updatedAt = v; }
    public boolean freeOn(LocalDate d) { return dates.contains(d); }
    /** Has the student ticked any day from today on? Without that we do not know when they are free. */
    public boolean hasUpcoming(LocalDate today) { for (LocalDate d : dates) if (!d.isBefore(today)) return true; return false; }
}
