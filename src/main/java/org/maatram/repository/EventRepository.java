package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface EventRepository extends JpaRepository<Event, Long> {
    /* Everything that lists, counts or acts by itself leaves a practice run out. */
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.practiceFrom is null")
    List<Event> real();
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.practiceFrom is not null order by e.id desc")
    List<Event> practices();
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.status = ?1 and e.practiceFrom is null order by e.startAt")
    List<Event> findByStatusOrderByStartAtAsc(EventStatus status);
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.status = ?1 and e.applyDeadline <= ?2 and e.practiceFrom is null")
    List<Event> findByStatusAndApplyDeadlineLessThanEqual(EventStatus status, Instant now);
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.status = ?1 and e.startAt <= ?2 and e.practiceFrom is null")
    List<Event> findByStatusAndStartAtLessThanEqual(EventStatus status, Instant at);
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.status = ?1 and e.startAt between ?2 and ?3 and e.practiceFrom is null")
    List<Event> findByStatusAndStartAtBetween(EventStatus status, Instant from, Instant to);
    @org.springframework.data.jpa.repository.Query("select count(e) from Event e where e.createdBy = ?1 and e.practiceFrom is null")
    long countByCreatedBy(Long createdBy);
    /** The volunteering, held until this change is stored: two students cannot take the last seat at the same moment. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.id = ?1")
    java.util.Optional<Event> hold(Long id);
}
