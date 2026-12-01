package org.maatram.controller;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/** The college list: the Office maintains it, students choose from it. */
@RestController
public class CollegeController {
    public record CollegeRequest(String name, String zone) {}
    private final CollegeRepository colleges;
    private final UserRepository users;
    private final AuditLogRepository audit;
    public CollegeController(CollegeRepository colleges, UserRepository users, AuditLogRepository audit) { this.colleges = colleges; this.users = users; this.audit = audit; }

    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CollegeIndex collegeIndex;
    static String norm(String v) { return org.maatram.service.Names.key(v); }

    /** Public: the sign-up form lists the colleges before the student has logged in. */
    @GetMapping("/api/colleges")
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        colleges.findAll().stream().sorted(Comparator.comparing(c -> c.getName().toLowerCase())).forEach(c ->
                out.add(Map.of("id", c.getId(), "name", c.getName(), "zone", c.getZone())));
        return out;
    }

    @PostMapping("/api/office/colleges")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> add(Authentication auth, @RequestBody CollegeRequest r) {
        String name = r.name() == null ? "" : r.name().trim().replaceAll("\\s+", " ");
        String zone = r.zone() == null ? "" : r.zone().trim();
        if (name.isEmpty() || zone.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "College name and zone are required");
        if (name.length() > 200 || zone.length() > 100) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name or zone is too long");
        for (College c : colleges.findAll()) if (norm(c.getName()).equals(norm(name))) throw new ResponseStatusException(HttpStatus.CONFLICT, "This college is already in the list");
        College c = colleges.save(new College(name, zone));
        if (collegeIndex != null) collegeIndex.refresh();
        audit.save(new AuditLog(users.findByEmail(auth.getName()).orElseThrow().getId(), "ADD_COLLEGE", "COLLEGE", c.getId(), null, zone, name));
        return Map.of("id", c.getId(), "name", c.getName(), "zone", c.getZone());
    }

    @DeleteMapping("/api/office/colleges/{id}")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> remove(@PathVariable Long id) {
        colleges.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "College not found"));
        colleges.deleteById(id);
        return Map.of("removed", true);
    }
}
