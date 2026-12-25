package org.maatram.repository;

import org.maatram.model.Attendance;
import org.maatram.model.AttendanceStatus;
import org.maatram.model.Event;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttendanceRepository extends JpaRepository<Attendance, Long> {
    @org.springframework.data.jpa.repository.Query("select count(a) from Attendance a where a.student = ?1 and a.status = ?2 and a.markedAt > ?3 and a.event.practiceFrom is null")
    long countByStudentAndStatusAndMarkedAtAfter(User student, AttendanceStatus status, Instant after);
    Optional<Attendance> findByCertificate(String number);
    @EntityGraph(attributePaths = {"student", "event"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Attendance> findByStatus(AttendanceStatus status);
    Optional<Attendance> findFirstByStudentAndStatusInOrderByMarkedAtDesc(User student, Collection<AttendanceStatus> statuses);
    Optional<Attendance> findByEventAndStudent(Event event, User student);
    @EntityGraph(attributePaths = {"student", "event"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Attendance> findByEvent(Event event);
    /** How often each student or volunteering has this mark, all in one question. */
    record Count(Long id, Long n) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.AttendanceRepository$Count(a.student.id, count(a)) from Attendance a where a.status = ?1 and a.markedAt > ?2 and a.event.practiceFrom is null group by a.student.id")
    List<Count> perStudent(AttendanceStatus status, Instant after);
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.AttendanceRepository$Count(a.event.id, count(a)) from Attendance a where a.status = ?1 group by a.event.id")
    List<Count> perEvent(AttendanceStatus status);
    /** Who had a seat somewhere and did not come. */
    record Missed(Long studentId, Long eventId) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.AttendanceRepository$Missed(a.student.id, a.event.id) from Attendance a where a.status = org.maatram.model.AttendanceStatus.ABSENT")
    List<Missed> missed();
    @EntityGraph(attributePaths = {"event", "student"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Attendance> findByStudent(User student);
}
