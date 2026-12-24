package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/**
 * A SPOC is chosen per event: one SELECTED student per college, valid for that event only.
 * Once the event is completed the badge disappears from the student's profile.
 */
@Service
public class SpocService {
    private static final Set<EventStatus> ACTIVE = EnumSet.of(EventStatus.PUBLISHED, EventStatus.APPLICATIONS_CLOSED, EventStatus.ALLOCATED, EventStatus.ONGOING);
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final EventRoleRepository roles;
    private final StudentProfileRepository profiles;
    private final AuditLogRepository audit;

    public SpocService(EventRepository events, EventApplicationRepository applications, EventRoleRepository roles,
                       StudentProfileRepository profiles, AuditLogRepository audit) {
        this.events = events; this.applications = applications; this.roles = roles; this.profiles = profiles; this.audit = audit;
    }

    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private static String norm(String v) { return org.maatram.service.Names.key(v); }
    private String collegeOf(User u) { return profiles.findByUser(u).map(p -> norm(p.getCollege())).orElse(""); }
    private Event event(Long id) { return events.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more")); }

    /** Students who are SPOC for this event right now (they must still be SELECTED). */
    public Set<Long> spocUserIds(Event e) {
        Set<Long> selected = new HashSet<>();
        for (EventApplication a : applications.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED) selected.add(a.getStudent().getId());
        Set<Long> out = new HashSet<>();
        for (EventRoleAssignment r : roles.findByEvent(e))
            if (r.getRole() == EventRoleType.SPOC && selected.contains(r.getUser().getId())) out.add(r.getUser().getId());
        return out;
    }

    /** Titles of the events this student is SPOC for and that are not finished yet. */
    public List<String> activeSpocEvents(User student) {
        List<String> out = new ArrayList<>();
        for (EventRoleAssignment r : roles.findByUser(student)) {
            if (r.getRole() != EventRoleType.SPOC || !ACTIVE.contains(r.getEvent().getStatus())) continue;
            boolean selected = applications.findByEventAndStudent(r.getEvent(), student).map(a -> a.getStatus() == ApplicationStatus.SELECTED).orElse(false);
            if (selected) out.add(r.getEvent().getTitle());
        }
        return out;
    }

    /** One SPOC per college among the selected students; keeps valid SPOCs, fills the gaps at random. */
    @Transactional
    public Map<String, Object> autoAssign(User actor, Long eventId, Random rnd) {
        Event e = event(eventId);
        if (e.getStatus() != EventStatus.ALLOCATED && e.getStatus() != EventStatus.ONGOING)
            throw err(HttpStatus.CONFLICT, "Give the seats first: SPOCs are chosen from the students who have one");
        Map<String, List<User>> byCollege = new TreeMap<>();
        for (EventApplication a : applications.findByEvent(e))
            if (a.getStatus() == ApplicationStatus.SELECTED) byCollege.computeIfAbsent(collegeOf(a.getStudent()), k -> new ArrayList<>()).add(a.getStudent());
        Set<Long> selectedIds = new HashSet<>();
        byCollege.values().forEach(l -> l.forEach(u -> selectedIds.add(u.getId())));
        Set<String> covered = new HashSet<>();
        for (EventRoleAssignment r : roles.findByEvent(e)) {
            if (r.getRole() != EventRoleType.SPOC) continue;
            if (!selectedIds.contains(r.getUser().getId()) || !covered.add(collegeOf(r.getUser()))) roles.delete(r);   // no longer selected, or a second one for the same college
        }
        int added = 0;
        for (Map.Entry<String, List<User>> g : byCollege.entrySet()) {
            if (covered.contains(g.getKey())) continue;
            User pick = g.getValue().get(rnd.nextInt(g.getValue().size()));
            roles.save(new EventRoleAssignment(e, pick, EventRoleType.SPOC, actor.getId()));
            added++;
        }
        audit.save(new AuditLog(actor.getId(), "SPOCS_ASSIGNED", "event", e.getId(), null, added + " new, " + byCollege.size() + " colleges", null));
        return Map.of("added", added, "colleges", byCollege.size());
    }

    /** Makes this selected student the SPOC of their college for the event, or removes them. */
    @Transactional
    public Map<String, Object> toggle(User actor, Long eventId, Long applicationId) {
        Event e = event(eventId);
        if (!ACTIVE.contains(e.getStatus())) throw err(HttpStatus.CONFLICT, "SPOCs can only be changed before the volunteering is finished");
        EventApplication a = applications.findById(applicationId).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Application not found"));
        if (!a.getEvent().getId().equals(e.getId())) throw err(HttpStatus.NOT_FOUND, "Application not found");
        if (a.getStatus() != ApplicationStatus.SELECTED) throw err(HttpStatus.CONFLICT, "Only selected students can be the SPOC");
        User s = a.getStudent();
        Optional<EventRoleAssignment> mine = roles.findByEvent(e).stream()
                .filter(r -> r.getRole() == EventRoleType.SPOC && r.getUser().getId().equals(s.getId())).findFirst();
        if (mine.isPresent()) {
            roles.delete(mine.get());
            audit.save(new AuditLog(actor.getId(), "SPOC_REMOVED", "event", e.getId(), null, null, s.getEmail()));
            return Map.of("spoc", false);
        }
        String college = collegeOf(s);
        for (EventRoleAssignment r : roles.findByEvent(e))
            if (r.getRole() == EventRoleType.SPOC && collegeOf(r.getUser()).equals(college)) roles.delete(r);   // one per college
        roles.save(new EventRoleAssignment(e, s, EventRoleType.SPOC, actor.getId()));
        audit.save(new AuditLog(actor.getId(), "SPOC_SET", "event", e.getId(), null, null, s.getEmail()));
        return Map.of("spoc", true);
    }
}
