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
    long countByStudentAndStatusAndMarkedAtAfter(User student, AttendanceStatus status, Instant after);
    Optional<Attendance> findFirstByStudentAndStatusInOrderByMarkedAtDesc(User student, Collection<AttendanceStatus> statuses);
    Optional<Attendance> findByEventAndStudent(Event event, User student);
    @EntityGraph(attributePaths = {"student", "event"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Attendance> findByEvent(Event event);
    /** How often each student or volunteering has this mark, all in one question. */
    record Count(Long id, Long n) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.AttendanceRepository$Count(a.student.id, count(a)) from Attendance a where a.status = ?1 and a.markedAt > ?2 group by a.student.id")
    List<Count> perStudent(AttendanceStatus status, Instant after);
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.AttendanceRepository$Count(a.event.id, count(a)) from Attendance a where a.status = ?1 group by a.event.id")
    List<Count> perEvent(AttendanceStatus status);
    @EntityGraph(attributePaths = {"event", "student"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Attendance> findByStudent(User student);
}
