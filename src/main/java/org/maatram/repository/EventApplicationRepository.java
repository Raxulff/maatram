package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.EventApplication;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface EventApplicationRepository extends JpaRepository<EventApplication, Long> {
    Optional<EventApplication> findByEventAndStudent(Event event, User student);
    List<EventApplication> findByEvent(Event event);
    List<EventApplication> findByStudent(User student);
    java.util.Optional<EventApplication> findFirstByEventAndStatusOrderByPriorityRankAsc(Event event, org.maatram.model.ApplicationStatus status);
}
