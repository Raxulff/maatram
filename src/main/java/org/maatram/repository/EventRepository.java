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
}
