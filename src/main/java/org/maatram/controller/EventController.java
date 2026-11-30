package org.maatram.controller;

import jakarta.validation.Valid;
import org.maatram.dto.EventDtos.*;
import org.maatram.model.Event;
import org.maatram.model.User;
import org.maatram.repository.EventRepository;
import org.maatram.repository.UserRepository;
import org.maatram.service.EventService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
public class EventController {
    private final UserRepository users;
    private final EventRepository events;
    private final EventService service;
    private final org.maatram.service.AllocationService allocation;
    private final org.maatram.repository.NotificationRepository notifications;

    public EventController(UserRepository users, EventRepository events, EventService service,
                           org.maatram.service.AllocationService allocation,
                           org.maatram.repository.NotificationRepository notifications) {
        this.users = users; this.events = events; this.service = service; this.allocation = allocation;
        this.notifications = notifications;
    }
    private User current(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.AllocationService allocationService;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.StudentProfileRepository profileRepo;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CollegeIndex collegeIndex;

    /** Who said yes to an event, in seat order (name and college only). Students see the events open to them. */
    @GetMapping("/api/student/events/{id}/board")
    @PreAuthorize("hasRole('STUDENT')")
    public java.util.List<java.util.Map<String, Object>> board(Authentication auth, @PathVariable Long id) {
        User me = current(auth);
        boolean ok = service.listForStudent(me).stream().anyMatch(v -> v.id().equals(id));     // also checks the student is verified
        if (!ok) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Event not found");
        return allocationService.board(events.findById(id).orElseThrow(), me);
    }
    @GetMapping("/api/office/events/{id}/board")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public java.util.List<java.util.Map<String, Object>> officeBoard(Authentication auth, @PathVariable Long id) {
        var e = events.findById(id).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        User me = current(auth);
        if (me.getRole() != org.maatram.model.Role.MODERATOR) {
            String zone = me.getRole() == org.maatram.model.Role.ZONE_INCHARGE ? me.getZone() : collegeIndex.zoneOf(me.getCollege());
            if (zone == null || !org.maatram.service.EventZones.forZone(e.getZone(), zone))
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "Event not found");
        }
        return allocationService.board(e, null);
    }

    // ---- Moderator ----
    @GetMapping("/api/office/events")
    @PreAuthorize("hasRole('MODERATOR')")
    public List<Event> list() { return events.findAll(); }

    @GetMapping("/api/office/events/{id}")
    @PreAuthorize("hasRole('MODERATOR')")
    public Event get(@PathVariable Long id) { return service.get(id); }

    @PostMapping("/api/office/events")
    @PreAuthorize("hasRole('MODERATOR')")
    public Event create(Authentication auth, @Valid @RequestBody EventRequest r) { return service.create(current(auth), r); }

    @PutMapping("/api/office/events/{id}")
    @PreAuthorize("hasRole('MODERATOR')")
    public Event update(Authentication auth, @PathVariable Long id, @Valid @RequestBody EventRequest r) {
        return service.update(current(auth), id, r);
    }

    public record AnnounceRequest(String audience, String message) {}
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.SpocService spocs;

    @PostMapping("/api/office/events/{id}/spocs/auto")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> autoSpocs(Authentication auth, @PathVariable Long id) { return spocs.autoAssign(current(auth), id, new java.util.Random()); }

    @PostMapping("/api/office/events/{id}/spoc/{appId}")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> toggleSpoc(Authentication auth, @PathVariable Long id, @PathVariable Long appId) { return spocs.toggle(current(auth), id, appId); }


    @DeleteMapping("/api/office/events/{id}")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> delete(Authentication auth, @PathVariable Long id) { service.delete(current(auth), id); return Map.of("deleted", true); }

    @PostMapping("/api/office/events/{id}/duplicate")
    @PreAuthorize("hasRole('MODERATOR')")
    public Event duplicate(Authentication auth, @PathVariable Long id) { return service.duplicate(current(auth), id); }

    @PostMapping("/api/office/events/{id}/announce")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> announce(Authentication auth, @PathVariable Long id, @RequestBody AnnounceRequest r) {
        return Map.of("sent", service.announce(current(auth), id, r.audience(), r.message()));
    }

    @PostMapping("/api/office/events/{id}/publish")
    @PreAuthorize("hasRole('MODERATOR')")
    public Event publish(Authentication auth, @PathVariable Long id) { return service.publish(current(auth), id); }

    @PostMapping("/api/office/events/{id}/close-applications")
    @PreAuthorize("hasRole('MODERATOR')")
    public Event close(Authentication auth, @PathVariable Long id) { return service.closeApplications(current(auth), id); }

    @GetMapping("/api/office/events/{id}/applications")
    @PreAuthorize("hasRole('MODERATOR')")
    public List<Map<String, Object>> applications(@PathVariable Long id) { return service.applicationsFor(id); }

    // ---- Allocation (moderator) ----
    @PostMapping("/api/office/events/{id}/run-allocation")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> runAllocation(Authentication auth, @PathVariable Long id) {
        return allocation.run(current(auth), id);
    }

    @PostMapping("/api/office/events/{id}/manual-add")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> manualAdd(Authentication auth, @PathVariable Long id, @RequestBody ManualAddRequest r) {
        var a = allocation.manualAdd(current(auth), id, r.studentId(), r.email(), r.reason());
        return Map.of("applicationId", a.getId(), "status", a.getStatus(), "source", a.getSource());
    }

    @PostMapping("/api/office/applications/{appId}/remove")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> remove(Authentication auth, @PathVariable Long appId, @RequestBody ReasonRequest r) {
        var a = allocation.remove(current(auth), appId, r.reason());
        return Map.of("applicationId", a.getId(), "status", a.getStatus());
    }

    @GetMapping("/api/office/events/{id}/audit")
    @PreAuthorize("hasRole('MODERATOR')")
    public List<org.maatram.model.AuditLog> audit(@PathVariable Long id) { return allocation.auditFor(id); }

    // ---- Instructions (moderator) ----
    @GetMapping("/api/office/events/{id}/instructions")
    @PreAuthorize("hasRole('MODERATOR')")
    public List<org.maatram.model.EventInstruction> instructions(@PathVariable Long id) { return service.instructionsFor(id); }

    @PostMapping("/api/office/events/{id}/instructions")
    @PreAuthorize("hasRole('MODERATOR')")
    public org.maatram.model.EventInstruction addInstruction(Authentication auth, @PathVariable Long id, @Valid @RequestBody InstructionRequest r) {
        return service.addInstruction(current(auth), id, r);
    }

    @DeleteMapping("/api/office/events/{id}/instructions/{iid}")
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> deleteInstruction(Authentication auth, @PathVariable Long id, @PathVariable Long iid) {
        service.deleteInstruction(current(auth), id, iid);
        return Map.of("deleted", true);
    }

    // ---- Student ----
    @GetMapping("/api/student/events/{id}/details")
    @PreAuthorize("hasRole('STUDENT')")
    public EventDetails details(Authentication auth, @PathVariable Long id) { return service.detailsForStudent(current(auth), id); }

    @GetMapping("/api/student/notifications")
    @PreAuthorize("hasRole('STUDENT')")
    public List<org.maatram.model.Notification> notifications(Authentication auth) {
        return notifications.findByUserIdOrderByIdDesc(current(auth).getId());
    }

    @GetMapping("/api/student/events")
    @PreAuthorize("hasRole('STUDENT')")
    public List<StudentEventView> studentEvents(Authentication auth) { return service.listForStudent(current(auth)); }

    @PostMapping("/api/student/events/{id}/respond")
    @PreAuthorize("hasRole('STUDENT')")
    public StudentEventView respond(Authentication auth, @PathVariable Long id, @Valid @RequestBody ApplyRequest r) {
        return service.respond(current(auth), id, r.response(), r.eagerness());
    }
}
