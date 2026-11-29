package org.maatram.repository;
import org.maatram.model.Contribution;
import org.maatram.model.ContributionStatus;
import org.maatram.model.ContributionKind;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ContributionRepository extends JpaRepository<Contribution, Long> {
    List<Contribution> findByStudent(User student);
    java.util.Optional<Contribution> findFirstByStudentAndSourceAndTitle(User student, org.maatram.model.ContributionSource source, String title);
    List<Contribution> findByStatus(ContributionStatus status);
    long countByStudentAndStatus(User student, ContributionStatus status);
    boolean existsByStudentAndKindAndStatus(User student, ContributionKind kind, ContributionStatus status);
}
