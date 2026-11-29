package org.maatram.repository;

import org.maatram.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface EventRoleRepository extends JpaRepository<EventRoleAssignment, Long> {
    List<EventRoleAssignment> findByEvent(Event event);
    List<EventRoleAssignment> findByUser(User user);
    boolean existsByUserAndRole(User user, EventRoleType role);
    boolean existsByEventAndUserAndRole(Event event, User user, EventRoleType role);
}
