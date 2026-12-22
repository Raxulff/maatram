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
    /** One line per student and volunteering whose seats were given, for the fair-share credits. */
    record SeatHistory(Long eventId, Long studentId, org.maatram.model.ApplicationStatus status, Boolean lateDrop, Integer rank) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$SeatHistory(a.event.id, a.student.id, a.status, a.lateDrop, a.priorityRank)"
            + " from EventApplication a where a.event.id <> ?1 and a.event.status in ?2")
    List<SeatHistory> seatHistory(Long exceptEventId, java.util.Collection<org.maatram.model.EventStatus> statuses);
    java.util.Optional<EventApplication> findFirstByEventAndStatusOrderByPriorityRankAsc(Event event, org.maatram.model.ApplicationStatus status);
}
