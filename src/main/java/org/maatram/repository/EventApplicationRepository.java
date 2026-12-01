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
    /** Selected seats still waiting for the student's confirmation. */
    List<EventApplication> findByStatusAndConfirmedAtIsNullAndConfirmByIsNotNull(org.maatram.model.ApplicationStatus status);
    long countByStudentAndLateDropTrueAndEvent_StartAtAfter(User student, java.time.Instant after);
    List<EventApplication> findByLateDropTrue();
    java.util.Optional<EventApplication> findFirstByEventAndStatusOrderByPriorityRankAsc(Event event, org.maatram.model.ApplicationStatus status);
}
