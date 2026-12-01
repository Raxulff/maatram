package org.maatram.service;

import org.maatram.dto.AuthDtos.AuthResponse;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.Comparator;

/**
 * "Try the demo": one read-only account per role. Demo users can look at everything their role can see,
 * but the sign-in filter refuses every change they try (see JwtFilter), so nothing they do is ever saved.
 */
@Service
public class DemoService {
    public static final String DOMAIN = "@demo-tour.maatram.invalid";
    public static boolean isDemo(String email) { return email != null && email.endsWith(DOMAIN); }

    private final UserRepository users;
    private final StudentProfileRepository profiles;
    private final CollegeRepository colleges;
    private final AuthService auth;

    public DemoService(UserRepository users, StudentProfileRepository profiles, CollegeRepository colleges, AuthService auth) {
        this.users = users; this.profiles = profiles; this.colleges = colleges; this.auth = auth;
    }

    @Transactional
    public AuthResponse signIn(String role) {
        String r = role == null ? "" : role.trim().toUpperCase();
        College c = colleges.findAll().stream().filter(x -> x.getZone() != null).min(Comparator.comparing(College::getName))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The demo is not ready yet"));
        User u = switch (r) {
            case "STUDENT" -> student(c);
            case "ANCHOR" -> official("anchor", Role.ANCHOR, "Demo Anchor", c.getName(), null);
            case "ZONE_INCHARGE" -> official("zone", Role.ZONE_INCHARGE, "Demo Zone In-charge", null, c.getZone());
            case "MODERATOR" -> official("office", Role.MODERATOR, "Demo Office", null, null);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose student, anchor, zone in-charge or moderator");
        };
        return auth.demoResponse(u);
    }

    private User official(String key, Role role, String name, String college, String zone) {
        User u = users.findByEmail(key + DOMAIN).orElseGet(() -> new User(key + DOMAIN));
        u.setRole(role); u.setOfficialName(name); u.setCollege(college); u.setZone(zone); u.setStaffStatus(null);
        return users.save(u);
    }

    private User student(College c) {
        User u = users.findByEmail("student" + DOMAIN).orElseGet(() -> users.save(new User("student" + DOMAIN)));
        if (profiles.findByUser(u).isEmpty()) {
            StudentProfile p = new StudentProfile();
            p.setUser(u); p.setName("Demo Student"); p.setCollege(c.getName()); p.setDegree("B.E."); p.setBranch("Computer Science and Engineering");
            p.setBatchStart(2024); p.setBatchEnd(2028); p.setPhone("9000000000"); p.setStatus(ProfileStatus.VERIFIED);
            profiles.save(p);
        }
        return u;
    }
}
