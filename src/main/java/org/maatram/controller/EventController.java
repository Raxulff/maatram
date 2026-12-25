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
        if (!ok) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "This volunteering does not exist any more");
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
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "This volunteering does not exist any more");
        }
        return allocationService.board(e, null);
    }

    // ---- Office: moderators everywhere, zone in-charges on the events of their zone ----
    private static final String RUNNERS = "hasAnyRole('MODERATOR','ZONE_INCHARGE')";
    @org.springframework.beans.factory.annotation.Autowired private com.fasterxml.jackson.databind.ObjectMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.EventReportService reports;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.EventApplicationRepository applicationRepo;

    /** A zone in-charge runs only events that name their zone; an event with no zone belongs to the office. */
    static boolean inScope(Event e, User me) {
        if (me.getRole() == org.maatram.model.Role.MODERATOR) return true;
        if (me.getRole() != org.maatram.model.Role.ZONE_INCHARGE || me.getZone() == null || me.getZone().isBlank()) return false;
        return e.getZone() != null && !e.getZone().isBlank() && org.maatram.service.EventZones.forZone(e.getZone(), me.getZone());
    }
    private static org.springframework.web.server.ResponseStatusException notFound(String what) {
        return new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, what + " not found");
    }
    /** The event if this official may run it, otherwise 404 (other zones' events are not revealed). */
    private Event scoped(Authentication auth, Long id) {
        Event e = service.get(id);
        if (!inScope(e, current(auth))) throw notFound("Volunteering");
        return e;
    }
    @GetMapping("/api/office/events")
    @PreAuthorize(RUNNERS)
    public List<Map<String, Object>> list(Authentication auth) {
        User me = current(auth);
        List<Event> mine = events.real().stream().filter(e -> inScope(e, me)).toList();
        var numbers = service.numbers(mine);
        return mine.stream().map(e -> {
            @SuppressWarnings("unchecked") Map<String, Object> m = new java.util.LinkedHashMap<>(mapper.convertValue(e, Map.class));
            m.putAll(numbers.get(e.getId()));
            return m; }).toList();
    }

    @GetMapping("/api/office/events/{id}")
    @PreAuthorize(RUNNERS)
    public Event get(Authentication auth, @PathVariable Long id) { return scoped(auth, id); }

    @PostMapping("/api/office/events")
    @PreAuthorize(RUNNERS)
    public Event create(Authentication auth, @Valid @RequestBody EventRequest r) { return service.create(current(auth), r); }

    @PutMapping("/api/office/events/{id}")
    @PreAuthorize(RUNNERS)
    public Event update(Authentication auth, @PathVariable Long id, @Valid @RequestBody EventRequest r) {
        scoped(auth, id);
        return service.update(current(auth), id, r);
    }

    /** Ready-made event types with a description, length and seats, to start a new event quickly. */
    @GetMapping("/api/office/event-templates")
    @PreAuthorize(RUNNERS)
    public List<Map<String, Object>> templates() { return org.maatram.service.EventTemplates.ALL; }

    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.SeatFiller filler;
    /** For each volunteering that still needs students: how many said yes and how many more are free that day. */
    @GetMapping("/api/office/events/free")
    @PreAuthorize(RUNNERS)
    public Map<Long, Map<String, Object>> free(Authentication auth) {
        User me = current(auth);
        return filler.overview(events.real().stream().filter(e -> inScope(e, me)).toList());
    }
    /** Asks the students who are free that day and have not answered. Each student is asked once. */
    @PostMapping("/api/office/events/{id}/ask-free")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> askFree(Authentication auth, @PathVariable Long id) {
        Event e = scoped(auth, id);
        return Map.of("asked", e.getStatus() == org.maatram.model.EventStatus.ALLOCATED ? filler.fill(id, true, true) : filler.askFree(e, false));
    }

    public record AnnounceRequest(String audience, String message) {}
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.SpocService spocs;

    @PostMapping("/api/office/events/{id}/spocs/auto")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> autoSpocs(Authentication auth, @PathVariable Long id) { scoped(auth, id); return spocs.autoAssign(current(auth), id, new java.util.Random()); }

    @PostMapping("/api/office/events/{id}/spoc/{appId}")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> toggleSpoc(Authentication auth, @PathVariable Long id, @PathVariable Long appId) { scoped(auth, id); return spocs.toggle(current(auth), id, appId); }

    @DeleteMapping("/api/office/events/{id}")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> delete(Authentication auth, @PathVariable Long id) { scoped(auth, id); service.delete(current(auth), id); return Map.of("deleted", true); }

    @PostMapping("/api/office/events/{id}/duplicate")
    @PreAuthorize(RUNNERS)
    public Event duplicate(Authentication auth, @PathVariable Long id) { scoped(auth, id); return service.duplicate(current(auth), id); }

    @PostMapping("/api/office/events/{id}/announce")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> announce(Authentication auth, @PathVariable Long id, @RequestBody AnnounceRequest r) {
        scoped(auth, id);
        return Map.of("sent", service.announce(current(auth), id, r.audience(), r.message()));
    }

    @PostMapping("/api/office/events/{id}/publish")
    @PreAuthorize(RUNNERS)
    public Event publish(Authentication auth, @PathVariable Long id) { scoped(auth, id); return service.publish(current(auth), id); }

    public record ReopenRequest(java.time.Instant until) {}
    /** Closed too early: students can say yes again. */
    @PostMapping("/api/office/events/{id}/reopen")
    @PreAuthorize(RUNNERS)
    public Event reopen(Authentication auth, @PathVariable Long id, @RequestBody(required = false) ReopenRequest r) { scoped(auth, id); return service.reopen(current(auth), id, r == null ? null : r.until()); }

    @PostMapping("/api/office/events/{id}/close-applications")
    @PreAuthorize(RUNNERS)
    public Event close(Authentication auth, @PathVariable Long id) { scoped(auth, id); return service.closeApplications(current(auth), id); }

    @GetMapping("/api/office/events/{id}/applications")
    @PreAuthorize(RUNNERS)
    public List<Map<String, Object>> applications(Authentication auth, @PathVariable Long id) { scoped(auth, id); return service.applicationsFor(id); }

    // ---- Allocation ----
    @PostMapping("/api/office/events/{id}/run-allocation")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> runAllocation(Authentication auth, @PathVariable Long id) {
        scoped(auth, id);
        return allocation.run(current(auth), id);
    }

    /** Nobody waits any longer: seats that are not confirmed go to the next students now. */
    @PostMapping("/api/office/events/{id}/pass-on")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> passOn(Authentication auth, @PathVariable Long id) { scoped(auth, id); return Map.of("passed", allocation.passOn(current(auth), id)); }

    public record PriorityRequest(String mode) {}
    /** Equal chance (everybody gets a turn) or More points first; used the next time seats are given. */
    @PostMapping("/api/office/events/{id}/priority")
    @PreAuthorize(RUNNERS)
    public Event setPriority(Authentication auth, @PathVariable Long id, @RequestBody PriorityRequest r) {
        scoped(auth, id);
        return allocation.setPriority(current(auth), id, r == null ? null : r.mode());
    }

    @PostMapping("/api/office/events/{id}/manual-add")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> manualAdd(Authentication auth, @PathVariable Long id, @RequestBody ManualAddRequest r) {
        scoped(auth, id);
        var a = allocation.manualAdd(current(auth), id, r.studentId(), r.email(), r.reason());
        return Map.of("applicationId", a.getId(), "status", a.getStatus(), "source", a.getSource());
    }

    @PostMapping("/api/office/applications/{appId}/remove")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> remove(Authentication auth, @PathVariable Long appId, @RequestBody ReasonRequest r) {
        var app = applicationRepo.findById(appId).orElseThrow(() -> notFound("Application"));
        if (!inScope(app.getEvent(), current(auth))) throw notFound("Application");
        var a = allocation.remove(current(auth), appId, r.reason());
        return Map.of("applicationId", a.getId(), "status", a.getStatus());
    }

    @GetMapping("/api/office/events/{id}/audit")
    @PreAuthorize(RUNNERS)
    public List<org.maatram.model.AuditLog> audit(Authentication auth, @PathVariable Long id) { scoped(auth, id); return allocation.auditFor(id); }

    // ---- Instructions ----
    @GetMapping("/api/office/events/{id}/instructions")
    @PreAuthorize(RUNNERS)
    public List<org.maatram.model.EventInstruction> instructions(Authentication auth, @PathVariable Long id) { scoped(auth, id); return service.instructionsFor(id); }

    @PostMapping("/api/office/events/{id}/instructions")
    @PreAuthorize(RUNNERS)
    public org.maatram.model.EventInstruction addInstruction(Authentication auth, @PathVariable Long id, @Valid @RequestBody InstructionRequest r) {
        scoped(auth, id);
        return service.addInstruction(current(auth), id, r);
    }

    @DeleteMapping("/api/office/events/{id}/instructions/{iid}")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> deleteInstruction(Authentication auth, @PathVariable Long id, @PathVariable Long iid) {
        scoped(auth, id);
        service.deleteInstruction(current(auth), id, iid);
        return Map.of("deleted", true);
    }

    // ---- Results ----
    /** What happened: attended (entry and exit), absent, without exit, walk-ins, seats, confirmations, late drops, by college. */
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.HomeVisitService homeVisits;
    public record HomesRequest(java.util.List<org.maatram.service.HomeVisitService.HomeInput> homes) {}
    /** Physical verification with many homes: the list of families, one seat per home. */
    @PutMapping("/api/office/events/{id}/homes")
    @PreAuthorize(RUNNERS)
    public java.util.List<Map<String, Object>> setHomes(Authentication auth, @PathVariable Long id, @RequestBody HomesRequest r) {
        return homeVisits.setHomes(scoped(auth, id), r == null ? null : r.homes());
    }
    @GetMapping("/api/office/events/{id}/homes")
    @PreAuthorize(RUNNERS)
    public java.util.List<Map<String, Object>> homes(Authentication auth, @PathVariable Long id) { return homeVisits.list(scoped(auth, id)); }

    @GetMapping("/api/office/events/{id}/summary")
    @PreAuthorize(RUNNERS)
    public Map<String, Object> summary(Authentication auth, @PathVariable Long id) { return reports.summary(scoped(auth, id)); }

    @GetMapping("/api/office/events/{id}/roster.xlsx")
    @PreAuthorize(RUNNERS)
    public org.springframework.http.ResponseEntity<byte[]> rosterXlsx(Authentication auth, @PathVariable Long id) { return reports.rosterXlsx(scoped(auth, id)); }

    @GetMapping("/api/office/events/{id}/report.xlsx")
    @PreAuthorize(RUNNERS)
    public org.springframework.http.ResponseEntity<byte[]> reportXlsx(Authentication auth, @PathVariable Long id) { return reports.reportXlsx(scoped(auth, id)); }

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

    /** "I'm coming": confirms a selected seat. 409 when the student has no seat. */
    @GetMapping("/api/student/events/{id}/report")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> myReport(Authentication auth, @PathVariable Long id) { return service.myReport(current(auth), id); }
    @PostMapping("/api/student/events/{id}/report")
    @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> saveReport(Authentication auth, @PathVariable Long id, @RequestBody EventService.ReportRequest r) { return service.saveReport(current(auth), id, r); }

    @PostMapping("/api/student/events/{id}/confirm")
    @PreAuthorize("hasRole('STUDENT')")
    public StudentEventView confirm(Authentication auth, @PathVariable Long id) { return service.confirm(current(auth), id); }

    @PostMapping("/api/student/events/{id}/respond")
    @PreAuthorize("hasRole('STUDENT')")
    public StudentEventView respond(Authentication auth, @PathVariable Long id, @Valid @RequestBody ApplyRequest r) {
        return service.respond(current(auth), id, r.response(), r.eagerness());
    }
}
