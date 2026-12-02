package org.maatram.repository;

import org.maatram.model.OfficeMessage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface OfficeMessageRepository extends JpaRepository<OfficeMessage, Long> {
    List<OfficeMessage> findTop30BySenderIdOrderByIdDesc(Long senderId);
}
