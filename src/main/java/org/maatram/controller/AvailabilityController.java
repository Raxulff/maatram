package org.maatram.controller;

import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.AvailabilityService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.Map;

@RestController
public class AvailabilityController {
    private final AvailabilityService service;
    private final UserRepository users;

    public AvailabilityController(AvailabilityService service, UserRepository users) { this.service = service; this.users = users; }
    private User me(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.AutoJoinService autoJoin;
    /** After any change: join open events that now fit (only when the student switched automatic joining on). */
    private Map<String, Object> withAutoJoin(User u, Map<String, Object> view) {
        int n = autoJoin.forStudent(u);
        Map<String, Object> m = new java.util.LinkedHashMap<>(view); m.put("autoJoinedNow", n); return m;
    }

    /** Switch "join automatically" on or off, with the eagerness to use. */
    @PutMapping("/api/student/auto")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> auto(Authentication auth, @RequestBody AvailabilityService.AutoRequest r) {
        User u = me(auth); return withAutoJoin(u, service.saveAuto(u, r));
    }

    @GetMapping("/api/student/availability")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> mine(Authentication auth) { return service.mine(me(auth)); }

    @PutMapping("/api/student/availability")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> save(Authentication auth, @RequestBody AvailabilityService.AvailabilityRequest r) { User u = me(auth); return withAutoJoin(u, service.save(u, r)); }

    /** Where the student lives and how far they can travel. */
    @PutMapping("/api/student/travel")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> travel(Authentication auth, @RequestBody AvailabilityService.TravelRequest r) { User u = me(auth); return withAutoJoin(u, service.saveTravel(u, r)); }

    /** Who can come on the event day: free / not free / not shared yet, for verified students of the given zones. */
    @GetMapping("/api/office/availability/check")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> check(@RequestParam Instant start, @RequestParam(required = false) Instant end,
                                     @RequestParam(required = false, defaultValue = "") String zones,
                                     @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng) {
        return service.check(start, end, zones, lat, lng);
    }

    /** Free students on each of the next 30 days, to pick the best day for an event. */
    @GetMapping("/api/office/availability/heatmap")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> heatmap(@RequestParam(required = false, defaultValue = "") String zones,
                                       @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng) {
        return service.heatmap(zones, lat, lng);
    }
}
