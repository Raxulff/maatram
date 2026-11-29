package org.maatram.repository;
import org.maatram.model.ProfileStatus;
import org.maatram.model.StudentProfile;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface StudentProfileRepository extends JpaRepository<StudentProfile, Long> {
    Optional<StudentProfile> findByUser(User user);
    List<StudentProfile> findByStatus(ProfileStatus status);
}
