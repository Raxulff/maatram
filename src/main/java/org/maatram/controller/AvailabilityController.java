package org.maatram.controller;

import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.AvailabilityService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;

@RestController
public class AvailabilityController {
    private final AvailabilityService service;
    private final UserRepository users;

    public AvailabilityController(AvailabilityService service, UserRepository users) { this.service = service; this.users = users; }
    private User me(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }

    @GetMapping("/api/student/availability")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> mine(Authentication auth) { return service.mine(me(auth)); }

    @PutMapping("/api/student/availability")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> save(Authentication auth, @RequestBody AvailabilityService.AvailabilityRequest r) { return service.save(me(auth), r); }

    /** Who can come: free / busy / outside usual times / not set, for verified students of the given zones. */
    @GetMapping("/api/office/availability/check")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> check(@RequestParam Instant start, @RequestParam(required = false) Instant end,
                                     @RequestParam(required = false, defaultValue = "") String zones) {
        return service.check(start, end, zones);
    }

    /** Free students per day and part of the day, to pick the best time for an event. */
    @GetMapping("/api/office/availability/heatmap")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> heatmap(@RequestParam(required = false, defaultValue = "") String zones,
                                       @RequestParam(required = false) LocalDate from,
                                       @RequestParam(required = false, defaultValue = "21") int days) {
        return service.heatmap(zones, from, days);
    }
}
