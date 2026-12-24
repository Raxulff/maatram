package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface EventRepository extends JpaRepository<Event, Long> {
    List<Event> findByStatusOrderByStartAtAsc(EventStatus status);
    List<Event> findByStatusAndApplyDeadlineLessThanEqual(EventStatus status, Instant now);
    List<Event> findByStatusAndStartAtLessThanEqual(EventStatus status, Instant at);
    List<Event> findByStatusAndStartAtBetween(EventStatus status, Instant from, Instant to);
    long countByCreatedBy(Long createdBy);
    /** The volunteering, held until this change is stored: two students cannot take the last seat at the same moment. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query("select e from Event e where e.id = ?1")
    java.util.Optional<Event> hold(Long id);
}
