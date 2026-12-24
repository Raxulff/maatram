package org.maatram.controller;

import org.maatram.model.*;
import org.maatram.repository.UserRepository;
import org.maatram.service.AttendanceService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
public class AttendanceController {
    public record RoleRequest(String email, EventRoleType role) {}
    /** scannedAt (milliseconds) only when the scan was made without internet and is sent later. */
    public record ScanRequest(String token, Long scannedAt) {}
    /** No status = take the mark away again. at (milliseconds) only when the tap was made without internet and is sent later. */
    public record ManualRequest(Long studentId, String email, AttendanceStatus status, String reason, Long at) {}

    private final UserRepository users;
    private final AttendanceService service;

    public AttendanceController(UserRepository users, AttendanceService service) { this.users = users; this.service = service; }
    private User current(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }
    /** Two phones can mark the same student in the same second: the slower one simply finds them present. */
    private static <T> T together(java.util.function.Supplier<T> job) {
        try { return job.get(); } catch (org.springframework.dao.DataIntegrityViolationException clash) { return job.get(); }
    }

    // ---- assign per-event roles (office) ----
    private static final String ASSIGNER = "hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')";

    @GetMapping("/api/office/events/{id}/roles")
    @PreAuthorize(ASSIGNER)
    public List<Map<String, Object>> roles(@PathVariable Long id) { return service.rolesFor(id); }

    @PostMapping("/api/office/events/{id}/roles")
    @PreAuthorize(ASSIGNER)
    public Map<String, Object> assign(Authentication auth, @PathVariable Long id, @RequestBody RoleRequest r) {
        var a = service.assign(current(auth), id, r.email(), r.role());
        return Map.of("id", a.getId(), "email", a.getUser().getEmail(), "role", a.getRole());
    }

    @DeleteMapping("/api/office/event-roles/{assignmentId}")
    @PreAuthorize(ASSIGNER)
    public Map<String, Object> unassign(Authentication auth, @PathVariable Long assignmentId) {
        service.unassign(current(auth), assignmentId); return Map.of("removed", true);
    }

    // ---- SPOC / SPEAKER ----
    @GetMapping("/api/staff/events")
    @PreAuthorize("isAuthenticated()")
    public List<Map<String, Object>> myEvents(Authentication auth) { return service.myStaffEvents(current(auth)); }

    @PostMapping("/api/staff/events/{id}/attendance/open")
    @PreAuthorize("isAuthenticated()")
    public Event open(Authentication auth, @PathVariable Long id) { return service.open(current(auth), id); }

    @PostMapping("/api/staff/events/{id}/attendance/scan")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> scan(Authentication auth, @PathVariable Long id, @RequestBody ScanRequest r) {
        User me = current(auth);
        java.time.Instant at = r.scannedAt() == null ? null : java.time.Instant.ofEpochMilli(r.scannedAt());
        return together(() -> service.scan(me, id, r.token(), at));
    }

    @PostMapping("/api/staff/events/{id}/attendance/manual")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> manual(Authentication auth, @PathVariable Long id, @RequestBody ManualRequest r) {
        User me = current(auth);
        java.time.Instant at = r.at() == null ? null : java.time.Instant.ofEpochMilli(r.at());
        return together(() -> service.manual(me, id, r.studentId(), r.email(), r.status(), r.reason(), at));
    }

    /** Everybody who is not marked yet, in one tap. */
    @PostMapping("/api/staff/events/{id}/attendance/rest")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> rest(Authentication auth, @PathVariable Long id, @RequestBody ManualRequest r) { return service.markRest(current(auth), id, r.status()); }

    /** The in-charge's QR screen: who came, who wants to join, and with codes=true the QR codes of the next half hour. */
    @GetMapping("/api/staff/events/{id}/attendance/live")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> live(Authentication auth, @PathVariable Long id, @RequestParam(defaultValue = "false") boolean codes) { return service.live(current(auth), id, codes); }

    @DeleteMapping("/api/staff/events/{id}/attendance/asks/{studentId}")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> dismiss(Authentication auth, @PathVariable Long id, @PathVariable Long studentId) {
        service.dismissAsk(current(auth), id, studentId); return Map.of("dismissed", true);
    }

    @GetMapping("/api/staff/events/{id}/attendance/find")
    @PreAuthorize("isAuthenticated()")
    public List<Map<String, Object>> find(Authentication auth, @PathVariable Long id, @RequestParam String q) { return service.find(current(auth), id, q); }

    @PostMapping("/api/staff/events/{id}/complete")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> complete(Authentication auth, @PathVariable Long id) { return service.complete(current(auth), id); }

    @GetMapping("/api/staff/events/{id}/attendance")
    @PreAuthorize("isAuthenticated()")
    public List<Map<String, Object>> roster(Authentication auth, @PathVariable Long id) { return service.roster(current(auth), id); }

    // ---- the student ----
    @GetMapping("/api/student/events/{id}/qr")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> qr(Authentication auth, @PathVariable Long id) { return service.ownQr(current(auth), id); }

    /** Today's volunteering, my mark, and my own QR for a venue without internet. */
    @GetMapping("/api/student/today")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> today(Authentication auth) { return service.today(current(auth)); }

    @PostMapping("/api/student/check-in")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> checkIn(Authentication auth, @RequestBody AttendanceService.CheckIn r) {
        User me = current(auth);
        return together(() -> service.checkIn(me, r));
    }

    @PostMapping("/api/student/events/{id}/said-there")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> saidThere(Authentication auth, @PathVariable Long id) { return service.saidThere(current(auth), id); }

    /** Open to everyone: the phone scanned the QR but nobody is signed in on it yet. */
    @PostMapping("/api/check-in/hold")
    public Map<String, Object> hold(@RequestBody AttendanceService.CheckIn r) { return service.hold(r.code()); }
}
