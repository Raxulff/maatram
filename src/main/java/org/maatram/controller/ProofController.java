package org.maatram.controller;

import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

/** What was really done: the certificates, the page that checks them, and the impact page. */
@RestController
public class ProofController {
    private final UserRepository users; private final CertificateService certificates; private final ImpactService impact; private final EventService events;
    public ProofController(UserRepository users, CertificateService certificates, ImpactService impact, EventService events) { this.users = users; this.certificates = certificates; this.impact = impact; this.events = events; }
    private User me(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(); }

    @GetMapping("/api/student/events/{id}/certificate")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> mine(Authentication a, @PathVariable Long id) { return certificates.mine(me(a), id); }

    @GetMapping("/api/office/events/{id}/certificates")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE')")
    public List<Map<String, Object>> all(Authentication a, @PathVariable Long id) {
        var e = events.get(id); User u = me(a);
        if (e.practice() ? !u.getId().equals(e.getCreatedBy()) : !EventController.inScope(e, u)) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Volunteering not found");
        return certificates.all(e);
    }

    /** Open to everybody: is this certificate real? */
    @GetMapping("/api/catalog/certificate/{number}")
    public Map<String, Object> check(@PathVariable String number) { return certificates.check(number); }
    /** Open to everybody: totals only, no names. */
    @GetMapping("/api/catalog/impact")
    public Map<String, Object> impact() { return impact.look(); }
}
