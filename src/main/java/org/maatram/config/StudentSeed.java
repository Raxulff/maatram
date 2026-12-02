package org.maatram.config;

import org.maatram.model.*;
import org.maatram.repository.StudentProfileRepository;
import org.maatram.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * Optional starter students (name and college only, from the participant sheet). They have NO phone number,
 * NO real email and cannot sign in; the internal id ends in ".invalid" and is never shown on screen.
 * Their profiles start as PENDING so the college anchors verify them like anyone else.
 * Switched on with SEED_STUDENTS=true; safe to run on every start.
 */
@Component
public class StudentSeed implements ApplicationRunner {
    public static final String INTERNAL_DOMAIN = "@students.maatram.invalid";
    private final UserRepository users;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private org.maatram.repository.AuditLogRepository auditRepo;
    private final StudentProfileRepository profiles;
    private final boolean enabled;

    public StudentSeed(UserRepository users, StudentProfileRepository profiles, @Value("${maatram.seed-students:false}") boolean enabled) {
        this.users = users; this.profiles = profiles; this.enabled = enabled;
    }

    private static String slug(String v) { return v.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", ""); }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        if (!enabled) return;
        Set<String> seen = new HashSet<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new ClassPathResource("students.csv").getInputStream(), StandardCharsets.UTF_8))) {
            String line = r.readLine();                                      // header
            while ((line = r.readLine()) != null) {
                int comma = line.indexOf(',');
                if (comma < 1) continue;
                String name = line.substring(0, comma).trim(), college = line.substring(comma + 1).trim();
                if (name.isEmpty() || college.isEmpty()) continue;
                String email = slug(name) + "." + slug(college).replaceAll("(.{0,28}).*", "$1") + INTERNAL_DOMAIN;
                if (!seen.add(email) || users.findByEmail(email).isPresent()) continue;
                if (auditRepo != null && auditRepo.existsByActionAndBeforeState("ACCOUNT_DELETED", email)) continue;   // deleted on purpose
                User u = new User(email);                                    // role STUDENT, no password: it cannot be used to sign in
                u = users.save(u);
                StudentProfile p = new StudentProfile();
                p.setUser(u); p.setName(name); p.setCollege(college);
                p.setBranch("Not provided"); p.setDegree("Not provided");
                p.setStatus(ProfileStatus.PENDING);
                profiles.save(p);
            }
        }
    }
}
