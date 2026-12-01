package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.HomeVisit;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface HomeVisitRepository extends JpaRepository<HomeVisit, Long> {
    List<HomeVisit> findByEventOrderByIdAsc(Event event);
    Optional<HomeVisit> findFirstByEventAndStudent(Event event, User student);
    long countByEvent(Event event);
}
