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
    public record ScanRequest(String token) {}
    public record ManualRequest(String email, AttendanceStatus status, String reason) {}

    private final UserRepository users;
    private final AttendanceService service;

    public AttendanceController(UserRepository users, AttendanceService service) { this.users = users; this.service = service; }
    private User current(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }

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
        return service.scan(current(auth), id, r.token());
    }

    @PostMapping("/api/staff/events/{id}/attendance/manual")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> manual(Authentication auth, @PathVariable Long id, @RequestBody ManualRequest r) {
        return service.manual(current(auth), id, r.email(), r.status(), r.reason());
    }

    public record CheckoutRequest(String email, String reason) {}
    @PostMapping("/api/staff/events/{id}/attendance/checkout")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> checkout(Authentication auth, @PathVariable Long id, @RequestBody CheckoutRequest r) {
        return service.checkout(current(auth), id, r.email(), r.reason());
    }

    @PostMapping("/api/staff/events/{id}/complete")
    @PreAuthorize("isAuthenticated()")
    public Map<String, Object> complete(Authentication auth, @PathVariable Long id) { return service.complete(current(auth), id); }

    @GetMapping("/api/staff/events/{id}/attendance")
    @PreAuthorize("isAuthenticated()")
    public List<Map<String, Object>> roster(Authentication auth, @PathVariable Long id) { return service.roster(current(auth), id); }

    // ---- student QR ----
    @GetMapping("/api/student/events/{id}/qr")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> qr(Authentication auth, @PathVariable Long id) { return service.qrToken(current(auth), id); }
}
