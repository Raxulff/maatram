package org.maatram.repository;

import org.maatram.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    List<Notification> findByUserIdOrderByIdDesc(Long userId);
    List<Notification> findTop50ByUserIdOrderByIdDesc(Long userId);
    List<Notification> findByEventIdAndType(Long eventId, String type);
    List<Notification> findByEventId(Long eventId);
    boolean existsByUserIdAndEventIdAndType(Long userId, Long eventId, String type);
    long countByUserIdAndReadAtIsNull(Long userId);
    List<Notification> findByUserIdAndEventIdAndReadAtIsNull(Long userId, Long eventId);
    List<Notification> findByUserIdAndReadAtIsNull(Long userId);
}
