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
    /** After any change: what the app says yes to for this student, or takes back because the plan changed. */
    private Map<String, Object> withAutoJoin(User u, Map<String, Object> view) {
        var c = autoJoin.forStudent(u);
        Map<String, Object> m = new java.util.LinkedHashMap<>(view);
        m.put("autoJoinedNow", c.joined().size()); m.put("joined", c.joined()); m.put("takenBack", c.takenBack());
        return m;
    }

    /** "Say yes for me": on for a week, off, or one more week. */
    @PutMapping("/api/student/auto")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> auto(Authentication auth, @RequestBody AvailabilityService.AutoRequest r) {
        User u = me(auth); var saved = service.saveAuto(u, r); autoJoin.answered(u);
        return withAutoJoin(u, saved);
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

    /** A zone in-charge looks at their own zone unless they name zones. */
    private String zonesFor(Authentication auth, String zones) {
        if (zones != null && !zones.isBlank()) return zones;
        User u = me(auth);
        return u.getRole() == org.maatram.model.Role.ZONE_INCHARGE && u.getZone() != null ? u.getZone() : "";
    }

    /** Who can come at that time: free, free but with another seat or too far, not free, not told yet. */
    @GetMapping("/api/office/availability/check")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE')")
    public Map<String, Object> check(Authentication auth, @RequestParam Instant start, @RequestParam(required = false) Instant end,
                                     @RequestParam(required = false, defaultValue = "") String zones,
                                     @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng, @RequestParam(required = false) Long event) {
        return service.check(start, end, zonesFor(auth, zones), lat, lng, event);
    }

    /** Free students on each of the next 30 days, to pick the best day for an event. */
    @GetMapping("/api/office/availability/heatmap")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE')")
    public Map<String, Object> heatmap(Authentication auth, @RequestParam(required = false, defaultValue = "") String zones,
                                       @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng, @RequestParam(required = false) Long event) {
        return service.heatmap(zonesFor(auth, zones), lat, lng, event);
    }

    /** The best days for a new event: for each of the next N days, free students of the zone and how many can reach the place. */
    @GetMapping("/api/office/availability/best-days")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE')")
    public java.util.List<Map<String, Object>> bestDays(Authentication auth, @RequestParam(required = false, defaultValue = "") String zone,
                                                        @RequestParam(required = false) Double lat, @RequestParam(required = false) Double lng,
                                                        @RequestParam(required = false, defaultValue = "30") int days) {
        return service.bestDays(zonesFor(auth, zone), lat, lng, Math.max(1, Math.min(90, days)));
    }
}
