package org.maatram.repository;

import org.maatram.model.Attendance;
import org.maatram.model.AttendanceStatus;
import org.maatram.model.Event;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AttendanceRepository extends JpaRepository<Attendance, Long> {
    long countByStudentAndStatusAndMarkedAtAfter(User student, AttendanceStatus status, Instant after);
    Optional<Attendance> findFirstByStudentAndStatusInOrderByMarkedAtDesc(User student, Collection<AttendanceStatus> statuses);
    Optional<Attendance> findByEventAndStudent(Event event, User student);
    List<Attendance> findByEvent(Event event);
    List<Attendance> findByStudent(User student);
}
