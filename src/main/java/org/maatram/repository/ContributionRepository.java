package org.maatram.repository;
import org.maatram.model.Contribution;
import org.maatram.model.ContributionStatus;
import org.maatram.model.ContributionKind;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ContributionRepository extends JpaRepository<Contribution, Long> {
    @EntityGraph(attributePaths = {"student"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Contribution> findByStudent(User student);
    java.util.Optional<Contribution> findFirstByStudentAndSourceAndTitle(User student, org.maatram.model.ContributionSource source, String title);
    @EntityGraph(attributePaths = {"student"}, type = EntityGraph.EntityGraphType.LOAD)
    List<Contribution> findByStatus(ContributionStatus status);
    /** Only what is needed to count points. */
    record Work(Long studentId, ContributionKind kind, org.maatram.model.ContributionSource source, org.maatram.model.ContributionCategory category) {}
    @org.springframework.data.jpa.repository.Query("select new org.maatram.repository.ContributionRepository$Work(c.student.id, c.kind, c.source, c.category) from Contribution c where c.status = org.maatram.model.ContributionStatus.VERIFIED")
    List<Work> accepted();
    long countByStudentAndStatus(User student, ContributionStatus status);
    boolean existsByStudentAndKindAndStatus(User student, ContributionKind kind, ContributionStatus status);
}
