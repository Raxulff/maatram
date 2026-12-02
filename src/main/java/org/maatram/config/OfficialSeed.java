package org.maatram.config;

import org.maatram.model.Role;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Creates the anchors (one per college) and the moderators listed in seed/officials.csv
 * (role,email,password,college,zone). The file stays on this computer and is never part of the code.
 * Only missing accounts are created, so it is safe on every start and works on any database.
 */
@Component
public class OfficialSeed implements ApplicationRunner {
    private final UserRepository users;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private org.maatram.repository.AuditLogRepository auditRepo;
    private final AuthService auth;
    private final String dir;

    public OfficialSeed(UserRepository users, AuthService auth, @Value("${maatram.seed-dir:./seed}") String dir) {
        this.users = users; this.auth = auth; this.dir = dir;
    }

    private static String norm(String v) { return org.maatram.service.Names.key(v); }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Path file = Path.of(dir, "officials.csv");
        if (!Files.isRegularFile(file)) return;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<User> all = users.findAll();
        for (int i = 1; i < lines.size(); i++) {
            String[] c = lines.get(i).split(",", -1);
            if (c.length < 5) continue;
            String role = c[0].trim(), email = c[1].trim().toLowerCase(), password = c[2].trim(), college = c[3].trim(), zone = c[4].trim();
            if (email.isEmpty() || password.length() < 8 || users.findByEmail(email).isPresent()) continue;
            if (auditRepo != null && auditRepo.existsByActionAndBeforeState("ACCOUNT_DELETED", email)) continue;   // deleted on purpose: never bring it back
            User u = new User(email);
            if (role.equals("ANCHOR")) {
                boolean taken = all.stream().anyMatch(x -> x.getRole() == Role.ANCHOR && x.getStaffStatus() == null && !org.maatram.service.DemoService.isDemo(x.getEmail()) && norm(x.getCollege()).equals(norm(college)));
                if (college.isEmpty() || taken) continue;                      // one anchor per college
                u.setRole(Role.ANCHOR); u.setCollege(college);
            } else if (role.equals("MODERATOR")) {
                u.setRole(Role.MODERATOR);
            } else if (role.equals("ZONE_INCHARGE")) {
                boolean taken = all.stream().anyMatch(x -> x.getRole() == Role.ZONE_INCHARGE && x.getStaffStatus() == null && !org.maatram.service.DemoService.isDemo(x.getEmail()) && norm(x.getZone()).equals(norm(zone)));
                if (zone.isEmpty() || taken) continue;                         // one in-charge per zone
                u.setRole(Role.ZONE_INCHARGE); u.setZone(org.maatram.service.Names.zone(zone));
            } else continue;
            // a bcrypt hash ($2a$/$2b$/$2y$) is stored as it is, so the hosted copy carries no plain passwords
            u.setPasswordHash(password.matches("^\\$2[aby]\\$\\d\\d\\$.{53}$") ? password : auth.hash(password));
            all.add(users.save(u));
        }
    }
}
