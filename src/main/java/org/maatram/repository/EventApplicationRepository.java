package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.EventApplication;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface EventApplicationRepository extends JpaRepository<EventApplication, Long> {
    Optional<EventApplication> findByEventAndStudent(Event event, User student);
    @EntityGraph(attributePaths = {"student", "event"}, type = EntityGraph.EntityGraphType.LOAD)
    List<EventApplication> findByEvent(Event event);
    @EntityGraph(attributePaths = {"event", "student"}, type = EntityGraph.EntityGraphType.LOAD)
    List<EventApplication> findByStudent(User student);
    /** Selected seats still waiting for the student's confirmation. */
    @EntityGraph(attributePaths = {"student", "event"}, type = EntityGraph.EntityGraphType.LOAD)
    List<EventApplication> findByStatusAndConfirmedAtIsNullAndConfirmByIsNotNull(org.maatram.model.ApplicationStatus status);
    long countByStudentAndLateDropTrueAndEvent_StartAtAfter(User student, java.time.Instant after);
    List<EventApplication> findByLateDropTrue();
    @EntityGraph(attributePaths = {"student", "event"}, type = EntityGraph.EntityGraphType.LOAD)
    List<EventApplication> findByReportCountIsNotNull();
    /** One line per student and volunteering whose seats were given: what it did to the credits (see CreditService). */
    record SeatHistory(Long eventId, Long studentId, org.maatram.model.ApplicationStatus status, Boolean lateDrop, Integer rank, Integer credit, Boolean home, java.time.Instant at) {}
    String HISTORY = "select new org.maatram.repository.EventApplicationRepository$SeatHistory(e.id, a.student.id, a.status, a.lateDrop, a.priorityRank, a.credit, e.privateVisit, coalesce(e.seatsAt, e.applyDeadline))"
            + " from EventApplication a join a.event e where e.status in ?1 and ";
    @org.springframework.data.jpa.repository.Query(HISTORY + "e.practiceFrom is null")
    List<SeatHistory> seatHistory(java.util.Collection<org.maatram.model.EventStatus> statuses);
    /** The same inside one practice run. */
    @org.springframework.data.jpa.repository.Query(HISTORY + "e.practiceFrom = ?2")
    List<SeatHistory> seatHistory(java.util.Collection<org.maatram.model.EventStatus> statuses, java.time.Instant practiceFrom);
    List<EventApplication> findByCreditIsNullAndEvent_StatusIn(java.util.Collection<org.maatram.model.EventStatus> statuses);
    /** The numbers of every volunteering in one question: who said yes, has a seat, confirmed it, still has to, and is waiting. */
    record Numbers(Long eventId, Long yes, Long seated, Long confirmed, Long awaiting, Long waiting) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$Numbers(a.event.id, sum(case when a.response = org.maatram.model.ApplicationResponse.ACCEPTED then 1L else 0L end),"
            + " sum(case when a.status = org.maatram.model.ApplicationStatus.SELECTED then 1L else 0L end), sum(case when a.status = org.maatram.model.ApplicationStatus.SELECTED and (a.confirmedAt is not null or a.confirmBy is null) then 1L else 0L end),"
            + " sum(case when a.status = org.maatram.model.ApplicationStatus.SELECTED and a.confirmedAt is null and a.confirmBy is not null then 1L else 0L end), sum(case when a.status = org.maatram.model.ApplicationStatus.WAITLISTED then 1L else 0L end)) from EventApplication a group by a.event.id")
    List<Numbers> numbers();
    long countByEventAndStatus(Event event, org.maatram.model.ApplicationStatus status);
    long countByEventAndResponse(Event event, org.maatram.model.ApplicationResponse response);
    /** A seat somebody has, with its time: used so that nobody gets two seats at the same time. */
    record SeatTime(Long studentId, Long eventId, String title, java.time.Instant startAt, java.time.Instant endAt) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$SeatTime(a.student.id, e.id, e.title, e.startAt, e.endAt)"
            + " from EventApplication a join a.event e where a.status = org.maatram.model.ApplicationStatus.SELECTED and e.status in ?1 and e.endAt > ?2 and e.practiceFrom is null")
    List<SeatTime> seatsHeld(java.util.Collection<org.maatram.model.EventStatus> statuses, java.time.Instant after);
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.EventApplicationRepository$SeatTime(a.student.id, e.id, e.title, e.startAt, e.endAt)"
            + " from EventApplication a join a.event e where a.student.id = ?1 and a.status = org.maatram.model.ApplicationStatus.SELECTED and e.status in ?2 and e.endAt > ?3 and e.practiceFrom is null")
    List<SeatTime> seatsHeldBy(Long studentId, java.util.Collection<org.maatram.model.EventStatus> statuses, java.time.Instant after);
}
