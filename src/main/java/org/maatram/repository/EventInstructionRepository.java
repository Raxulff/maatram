package org.maatram.repository;

import org.maatram.model.Event;
import org.maatram.model.EventInstruction;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface EventInstructionRepository extends JpaRepository<EventInstruction, Long> {
    List<EventInstruction> findByEventOrderByIdAsc(Event event);
}
