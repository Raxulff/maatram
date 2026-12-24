package org.maatram.repository;
import org.maatram.model.ProfileStatus;
import org.maatram.model.StudentProfile;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface StudentProfileRepository extends JpaRepository<StudentProfile, Long> {
    Optional<StudentProfile> findByUser(User user);
    @EntityGraph(attributePaths = {"user"}, type = EntityGraph.EntityGraphType.LOAD)
    List<StudentProfile> findByStatus(ProfileStatus status);
    @EntityGraph(attributePaths = {"user"}, type = EntityGraph.EntityGraphType.LOAD)
    List<StudentProfile> findByUserIn(java.util.Collection<User> users);
    @EntityGraph(attributePaths = {"user"}, type = EntityGraph.EntityGraphType.LOAD)
    @Override List<StudentProfile> findAll();
    /** By part of the name or of the mobile number; both patterns come with their % signs. */
    @org.springframework.data.jpa.repository.Query("select p from StudentProfile p where lower(p.name) like ?1 or p.phone like ?2 order by p.name")
    List<StudentProfile> search(String name, String phone, org.springframework.data.domain.Pageable page);
}
