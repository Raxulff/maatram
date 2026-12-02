package org.maatram.repository;
import org.maatram.model.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findByEntityAndEntityIdOrderByIdDesc(String entity, Long entityId);
    /** True when an account with this email was deleted (AccountService records the old email). */
    boolean existsByActionAndBeforeState(String action, String beforeState);
}
