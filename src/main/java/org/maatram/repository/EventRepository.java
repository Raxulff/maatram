package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.EventStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.List;

public interface EventRepository extends JpaRepository<Event, Long> {
    List<Event> findByStatusOrderByStartAtAsc(EventStatus status);
    List<Event> findByStatusAndApplyDeadlineLessThanEqual(EventStatus status, Instant now);
    long countByCreatedBy(Long createdBy);
}
