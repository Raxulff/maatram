package org.maatram.controller;

import org.maatram.dto.AuthDtos.AuthResponse;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.PracticeService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/** Showing the planner to somebody: see PracticeService. */
@RestController
public class PracticeController {
    private static final String LEADS = "hasAnyRole('MODERATOR','ZONE_INCHARGE')";
    public record Join(String code, String name) {}
    private final UserRepository users; private final PracticeService practice;
    public PracticeController(UserRepository users, PracticeService practice) { this.users = users; this.practice = practice; }
    private User me(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(); }

    /** The run that is open, or nothing. */
    @GetMapping("/api/office/practice")
    @PreAuthorize(LEADS)
    public Map<String, Object> current(Authentication a) { User u = me(a); return practice.current(u).map(e -> practice.state(u, e.getId())).orElse(Map.of()); }
    @PostMapping("/api/office/practice")
    @PreAuthorize(LEADS)
    public Map<String, Object> start(Authentication a, @RequestBody(required = false) PracticeService.Plan plan) { User u = me(a); return practice.state(u, practice.start(u, plan).getId()); }
    /** 1,000 students, a few seats: who goes, time after time. */
    @GetMapping("/api/office/practice/thousand")
    @PreAuthorize(LEADS)
    public org.maatram.allocation.TurnShow.Show thousand(@RequestParam(defaultValue = "50") int seats) { return PracticeService.thousand(seats); }
    @GetMapping("/api/office/practice/{id}")
    @PreAuthorize(LEADS)
    public Map<String, Object> state(Authentication a, @PathVariable Long id) { return practice.state(me(a), id); }
    @PostMapping("/api/office/practice/{id}/{step}")
    @PreAuthorize(LEADS)
    public Map<String, Object> step(Authentication a, @PathVariable Long id, @PathVariable String step, @RequestParam(defaultValue = "1") int n) { return practice.step(me(a), id, step, n); }
    @DeleteMapping("/api/office/practice/{id}")
    @PreAuthorize(LEADS)
    public Map<String, Object> clear(Authentication a, @PathVariable Long id) { practice.clear(practice.mine(me(a), id)); return Map.of("deleted", true); }

    /** The QR for the room opens /p/<code>. */
    @GetMapping("/api/auth/practice/{code}")
    public Map<String, Object> look(@PathVariable String code) { return practice.look(code); }
    @PostMapping("/api/auth/practice")
    public AuthResponse guest(@RequestBody Join r) { return practice.guest(r.code(), r.name()); }
    @PostMapping("/api/student/practice")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> join(Authentication a, @RequestBody Join r) { return practice.join(me(a), r.code()); }
}
