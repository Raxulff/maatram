package org.maatram.repository;

import org.maatram.model.PushKeys;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface PushKeysRepository extends JpaRepository<PushKeys, Long> {
    Optional<PushKeys> findFirstByOrderByIdAsc();
}
