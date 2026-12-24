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
    record SeatHistory(Long eventId, Long studentId, org.maatram.model.ApplicationStatus status, Boolean lateDrop, Integer rank, Double earned) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$SeatHistory(a.event.id, a.student.id, a.status, a.lateDrop, a.priorityRank, a.creditEarned)"
            + " from EventApplication a where a.event.id <> ?1 and a.event.status in ?2")
    List<SeatHistory> seatHistory(Long exceptEventId, java.util.Collection<org.maatram.model.EventStatus> statuses);
    List<EventApplication> findByCreditEarnedIsNullAndEvent_StatusIn(java.util.Collection<org.maatram.model.EventStatus> statuses);
    long countByEventAndStatus(Event event, org.maatram.model.ApplicationStatus status);
    long countByEventAndResponse(Event event, org.maatram.model.ApplicationResponse response);
    /** A seat somebody has, with its time: used so that nobody gets two seats at the same time. */
    record SeatTime(Long studentId, Long eventId, String title, java.time.Instant startAt, java.time.Instant endAt) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$SeatTime(a.student.id, e.id, e.title, e.startAt, e.endAt)"
            + " from EventApplication a join a.event e where a.status = org.maatram.model.ApplicationStatus.SELECTED and e.status in ?1 and e.endAt > ?2")
    List<SeatTime> seatsHeld(java.util.Collection<org.maatram.model.EventStatus> statuses, java.time.Instant after);
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$SeatTime(a.student.id, e.id, e.title, e.startAt, e.endAt)"
            + " from EventApplication a join a.event e where a.student.id = ?1 and a.status = org.maatram.model.ApplicationStatus.SELECTED and e.status in ?2 and e.endAt > ?3")
    List<SeatTime> seatsHeldBy(Long studentId, java.util.Collection<org.maatram.model.EventStatus> statuses, java.time.Instant after);
}
