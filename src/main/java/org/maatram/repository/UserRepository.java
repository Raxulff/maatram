package org.maatram.repository;
import org.maatram.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByEmail(String email);
    java.util.List<User> findByEmailStartingWithAndEmailEndingWith(String start, String end);
    /** Anchors, zone in-charges and the office: a few people, not all the students. */
    @org.springframework.data.jpa.repository.Query("select u from User u where u.role <> org.maatram.model.Role.STUDENT")
    java.util.List<User> officials();
}
