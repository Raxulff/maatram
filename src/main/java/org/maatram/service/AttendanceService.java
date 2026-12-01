package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** P5: per-event roles, QR attendance, manual overrides, completion -> verified contributions. */
@Service
public class AttendanceService {
    public static final long QR_TTL_SECONDS = 30;
    private static final Set<Role> ASSIGNERS = Set.of(Role.MODERATOR, Role.ANCHOR, Role.ZONE_INCHARGE, Role.SITE_INCHARGE);

    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final EventRoleRepository roles;
    private final AttendanceRepository attendance;
    private final ContributionRepository contributions;
    private final UserRepository users;
    private final AuditLogRepository audit;
    private final NotificationRepository notifications;
    private final byte[] secret;
    @org.springframework.beans.factory.annotation.Autowired private StudentProfileRepository profileRepo;
    private final Map<String, Long> usedNonces = new ConcurrentHashMap<>();

    public AttendanceService(EventRepository events, EventApplicationRepository applications, EventRoleRepository roles,
                             AttendanceRepository attendance, ContributionRepository contributions, UserRepository users,
                             AuditLogRepository audit, NotificationRepository notifications,
                             @Value("${maatram.jwt-secret}") String secret) {
        this.events = events; this.applications = applications; this.roles = roles; this.attendance = attendance;
        this.contributions = contributions; this.users = users; this.audit = audit; this.notifications = notifications;
        this.secret = ("qr:" + secret).getBytes(StandardCharsets.UTF_8);
    }

    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private Event event(Long id) { return events.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Event not found")); }
    private static String requireReason(String r) {
        if (r == null || r.isBlank()) throw err(HttpStatus.BAD_REQUEST, "A reason is required");
        return r.trim();
    }
    private void log(User actor, String action, Event e, String before, String after, String reason) {
        log(actor == null ? null : actor.getId(), action, e, before, after, reason);
    }
    /** A null actor is the system (automatic open / complete). */
    private void log(Long actorId, String action, Event e, String before, String after, String reason) {
        audit.save(new AuditLog(actorId, action, "event", e.getId(), before, after, reason));
    }
    /** The office, or the zone in-charge of the event's zone. */
    private void requireOfficial(Event e, User u) {
        if (u.getRole() == Role.MODERATOR) return;
        if (u.getRole() == Role.ZONE_INCHARGE && u.getZone() != null && EventZones.forZone(e.getZone(), u.getZone())) return;
        throw err(HttpStatus.FORBIDDEN, "Only the zone in-charge of this event or the office can do this");
    }
    private void requireRole(Event e, User u, EventRoleType... any) {
        if (u.getRole() == Role.MODERATOR) return;                      // the office can always take attendance
        // the zone in-charge of the event's zone takes attendance at the venue
        if (u.getRole() == Role.ZONE_INCHARGE && u.getZone() != null && EventZones.forZone(e.getZone(), u.getZone())) return;
        boolean stillSelected = applications.findByEventAndStudent(e, u).map(a -> a.getStatus() == ApplicationStatus.SELECTED).orElse(false);
        if (stillSelected) for (EventRoleType t : any) if (roles.existsByEventAndUserAndRole(e, u, t)) return;
        throw err(HttpStatus.FORBIDDEN, "You do not hold the required role for this event");
    }
    @org.springframework.beans.factory.annotation.Autowired private CollegeIndex collegeIndex;
    /** Who may hand out roles at this event: the office, the zone in-charge of its zone, or an anchor whose college is in its zone. */
    private void requireAssigner(Event e, User actor) {
        if (!ASSIGNERS.contains(actor.getRole())) throw err(HttpStatus.FORBIDDEN, "Not allowed to assign event roles");
        if (actor.getRole() == Role.MODERATOR) return;
        String zone = actor.getRole() == Role.ZONE_INCHARGE ? actor.getZone() : collegeIndex.zoneOf(actor.getCollege());
        if (zone != null && EventZones.forZone(e.getZone(), zone)) return;
        throw err(HttpStatus.FORBIDDEN, "This event is outside your zone");
    }
    private static final java.time.ZoneId IST = java.time.ZoneId.of("Asia/Kolkata");

    // ---------------- per-event roles ----------------

    @Transactional
    public EventRoleAssignment assign(User actor, Long eventId, String email, EventRoleType type) {
        if (type == null) throw err(HttpStatus.BAD_REQUEST, "Role must be SPOC or SPEAKER");
        Event e = event(eventId); requireAssigner(e, actor);
        if (e.getStatus() == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "Event is completed");
        User u = users.findByEmail(email == null ? "" : email.trim().toLowerCase())
                .orElseThrow(() -> err(HttpStatus.NOT_FOUND, "No user with that email. They must sign in once first."));
        boolean selected = applications.findByEventAndStudent(e, u).map(a -> a.getStatus() == ApplicationStatus.SELECTED).orElse(false);
        if (u.getRole() != Role.STUDENT || !selected) throw err(HttpStatus.BAD_REQUEST, "Only a student selected for this event can be its " + type);
        if (roles.existsByEventAndUserAndRole(e, u, type)) throw err(HttpStatus.CONFLICT, "Already assigned");
        var a = roles.save(new EventRoleAssignment(e, u, type, actor.getId()));
        log(actor, "ROLE_ASSIGNED", e, null, type + ":" + u.getEmail(), null);
        notifications.save(new Notification(u.getId(), "EVENT_ROLE", e.getId(),
                "You are the " + type + " for " + e.getTitle() + "."));
        return a;
    }

    @Transactional
    public void unassign(User actor, Long assignmentId) {
        var a = roles.findById(assignmentId).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Assignment not found"));
        requireAssigner(a.getEvent(), actor);
        log(actor, "ROLE_REMOVED", a.getEvent(), a.getRole() + ":" + a.getUser().getEmail(), null, null);
        roles.delete(a);
    }

    public List<Map<String, Object>> rolesFor(Long eventId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (var a : roles.findByEvent(event(eventId)))
            out.add(Map.of("id", a.getId(), "email", a.getUser().getEmail(), "role", a.getRole()));
        return out;
    }

    /** Events where this person holds a role, with their roles. */
    public List<Map<String, Object>> myStaffEvents(User u) {
        Map<Long, Map<String, Object>> byEvent = new LinkedHashMap<>();
        for (var a : roles.findByUser(u)) {
            var m = byEvent.computeIfAbsent(a.getEvent().getId(), k -> {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("event", a.getEvent()); x.put("roles", new ArrayList<String>()); return x; });
            @SuppressWarnings("unchecked") var list = (List<String>) m.get("roles");
            list.add(a.getRole().name());
        }
        // the zone in-charge takes attendance at every event of their zone
        if (u.getRole() == Role.ZONE_INCHARGE && u.getZone() != null)
            for (Event e : events.findAll()) {
                boolean recent = e.getStatus() == EventStatus.ALLOCATED || e.getStatus() == EventStatus.ONGOING
                        || (e.getStatus() == EventStatus.COMPLETED && e.getEndAt() != null && e.getEndAt().isAfter(Instant.now().minus(java.time.Duration.ofDays(14))));
                if (!recent || !EventZones.forZone(e.getZone(), u.getZone())) continue;
                var m = byEvent.computeIfAbsent(e.getId(), k -> { Map<String, Object> x = new LinkedHashMap<>(); x.put("event", e); x.put("roles", new ArrayList<String>()); return x; });
                @SuppressWarnings("unchecked") var list = (List<String>) m.get("roles");
                list.add("ZONE_INCHARGE");
            }
        return new ArrayList<>(byEvent.values());
    }

    // ---------------- open / complete ----------------

    @Transactional
    public Event open(User actor, Long eventId) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() == EventStatus.ONGOING) return e;
        if (e.getStatus() != EventStatus.ALLOCATED) throw err(HttpStatus.CONFLICT, "Attendance can open only after allocation");
        if (e.getStartAt() != null && Instant.now().isBefore(e.getStartAt().minus(java.time.Duration.ofHours(12))))
            throw err(HttpStatus.CONFLICT, "Attendance opens on the day of the event (up to 12 hours before it starts)");
        e.setStatus(EventStatus.ONGOING); events.save(e);
        log(actor, "ATTENDANCE_OPENED", e, "ALLOCATED", "ONGOING", null);
        return e;
    }

    /** Opens attendance automatically shortly before the start (the system is the actor). */
    @Transactional
    public void openAuto(Event e) {
        if (e.getStatus() != EventStatus.ALLOCATED) return;
        e.setStatus(EventStatus.ONGOING); events.save(e);
        log((Long) null, "ATTENDANCE_OPENED_AUTO", e, "ALLOCATED", "ONGOING", "Opened automatically before the start");
    }

    @Transactional
    public Map<String, Object> complete(User actor, Long eventId) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "Event is not ongoing");
        if (e.getStartAt() != null && Instant.now().isBefore(e.getStartAt())) throw err(HttpStatus.CONFLICT, "The event has not started yet");
        return finish(e, actor.getId());
    }

    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private EventReportService reports;

    /**
     * Completes an ONGOING event: selected students without a record are marked absent, entry+exit attendance becomes
     * verified contributions, and the zone in-charges and the office are told the report is ready. A null actor is the system.
     */
    @Transactional
    public Map<String, Object> finish(Event e, Long actorId) {
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "Event is not ongoing");
        int absent = 0, created = 0;
        for (var app : applications.findByEvent(e)) {
            if (app.getStatus() != ApplicationStatus.SELECTED) continue;
            if (attendance.findByEventAndStudent(e, app.getStudent()).isEmpty()) {
                Attendance a = new Attendance(); a.setEvent(e); a.setStudent(app.getStudent());
                a.setStatus(AttendanceStatus.ABSENT); a.setMethod(AttendanceMethod.MANUAL); a.setMarkedBy(actorId);
                a.setEditReason("No attendance recorded"); attendance.save(a); absent++;
                notifications.save(new Notification(app.getStudent().getId(), "ABSENT", e.getId(),
                        "You were marked absent for " + e.getTitle() + "."));
            }
        }
        e.setStatus(EventStatus.COMPLETED); events.save(e);
        int noExit = 0;
        for (var a : attendance.findByEvent(e)) {
            if (syncContribution(e, a, actorId)) created++;
            if (a.getStatus() == AttendanceStatus.PRESENT && a.getCheckOutAt() == null) {
                noExit++;
                notifications.save(new Notification(a.getStudent().getId(), "NO_EXIT", e.getId(),
                        "Your exit from " + e.getTitle() + " was not recorded, so it was not counted yet. Ask your zone in-charge to mark your exit."));
            }
        }
        log(actorId, actorId == null ? "EVENT_COMPLETED_AUTO" : "EVENT_COMPLETED", e, "ONGOING", "COMPLETED", null);
        if (reports != null) reports.announceReport(e);
        return Map.of("status", e.getStatus(), "markedAbsent", absent, "contributionsCreated", created, "noExit", noExit);
    }

    private static String contributionTitle(Event e) { return "Volunteering: " + e.getTitle() + " (#" + e.getId() + ")"; }

    /** After completion: PRESENT -> one VERIFIED APP_ATTENDANCE contribution; any other status withdraws it. */
    private boolean syncContribution(Event e, Attendance a, Long actorId) {
        if (e.getStatus() != EventStatus.COMPLETED) return false;
        var existing = contributions.findFirstByStudentAndSourceAndTitle(a.getStudent(), ContributionSource.APP_ATTENDANCE, contributionTitle(e));
        if (a.completed()) {
            if (existing.isPresent()) {
                var c = existing.get();
                if (c.getStatus() == ContributionStatus.VERIFIED) return false;
                c.setStatus(ContributionStatus.VERIFIED); c.setRejectReason(null); contributions.save(c); return true;
            }
            var c = new Contribution();
            c.setStudent(a.getStudent()); c.setTitle(contributionTitle(e)); c.setDescription("Attended via Maatram app");
            c.setDate(e.getStartAt().atZone(IST).toLocalDate());
            c.setSource(ContributionSource.APP_ATTENDANCE); c.setStatus(ContributionStatus.VERIFIED);
            c.setKind(ContributionKind.CURRENT); c.setVerifiedBy(actorId); c.setVerifiedAt(Instant.now());
            contributions.save(c);
            notifications.save(new Notification(a.getStudent().getId(), "CONTRIBUTION", e.getId(),
                    "Your attendance at " + e.getTitle() + " was added as a verified contribution."));
            return true;
        }
        existing.ifPresent(c -> {
            if (c.getStatus() == ContributionStatus.VERIFIED) {
                c.setStatus(ContributionStatus.REJECTED); c.setRejectReason("Attendance changed to " + a.getStatus());
                contributions.save(c);
            }
        });
        return false;
    }

    // ---------------- QR ----------------

    private String hmac(String payload) {
        try {
            Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(secret, "HmacSHA256"));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) { throw new IllegalStateException(ex); }
    }

    /** Student side: a short-lived signed token to show as a QR. Only SELECTED students, while the event is ongoing. */
    public Map<String, Object> qrToken(User student, Long eventId) {
        Event e = event(eventId);
        var app = applications.findByEventAndStudent(e, student).orElse(null);
        if (app == null || app.getStatus() != ApplicationStatus.SELECTED) throw err(HttpStatus.FORBIDDEN, "Only selected students can check in");
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "Attendance is not open yet");
        if (attendance.findByEventAndStudent(e, student).map(Attendance::completed).orElse(false))
            throw err(HttpStatus.CONFLICT, "Your entry and exit are both recorded");
        long now = System.currentTimeMillis();
        String payload = student.getId() + "." + e.getId() + "." + now + "." + UUID.randomUUID().toString().replace("-", "");
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8)) + "." + hmac(payload);
        return Map.of("token", token, "expiresInSeconds", QR_TTL_SECONDS);
    }

    @Transactional
    public Map<String, Object> scan(User spoc, Long eventId, String token) {
        Event e = event(eventId); requireRole(e, spoc, EventRoleType.SPOC);
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "Attendance is not open");
        String[] parts = token == null ? new String[0] : token.trim().split("\\.");
        if (parts.length != 2) throw err(HttpStatus.BAD_REQUEST, "Invalid QR code");
        String payload;
        try { payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8); }
        catch (IllegalArgumentException ex) { throw err(HttpStatus.BAD_REQUEST, "Invalid QR code"); }
        if (!MessageDigest.isEqual(hmac(payload).getBytes(StandardCharsets.UTF_8), parts[1].getBytes(StandardCharsets.UTF_8)))
            throw err(HttpStatus.BAD_REQUEST, "Invalid QR code");
        String[] f = payload.split("\\.");
        if (f.length != 4) throw err(HttpStatus.BAD_REQUEST, "Invalid QR code");
        long uid, eid, issued;
        try { uid = Long.parseLong(f[0]); eid = Long.parseLong(f[1]); issued = Long.parseLong(f[2]); }
        catch (NumberFormatException ex) { throw err(HttpStatus.BAD_REQUEST, "Invalid QR code"); }
        if (eid != e.getId()) throw err(HttpStatus.BAD_REQUEST, "This QR code is for a different event");
        long nowMs = System.currentTimeMillis();
        long age = nowMs - issued;
        if (age > QR_TTL_SECONDS * 1000 || age < -5000) throw err(HttpStatus.GONE, "QR code expired. Ask the student to refresh it.");
        usedNonces.values().removeIf(t -> t < nowMs);
        if (usedNonces.putIfAbsent(f[3], issued + QR_TTL_SECONDS * 1000 + 5000) != null)
            throw err(HttpStatus.CONFLICT, "This QR code was already used");
        User student = users.findById(uid).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        if (student.getId().equals(spoc.getId())) throw err(HttpStatus.FORBIDDEN, "You cannot record your own attendance. Ask the zone in-charge or another helper to scan you.");
        var app = applications.findByEventAndStudent(e, student).orElse(null);
        if (app == null || app.getStatus() != ApplicationStatus.SELECTED)
            throw err(HttpStatus.FORBIDDEN, "Student is not selected for this event. Use a manual walk-in with a reason.");
        var existing = attendance.findByEventAndStudent(e, student);
        Instant now = Instant.now();
        String name = profileRepo.findByUser(student).map(StudentProfile::getName).orElse(student.getEmail());
        if (existing.isPresent() && existing.get().getStatus() == AttendanceStatus.PRESENT) {   // second scan: leaving
            Attendance a = existing.get();
            if (a.getCheckOutAt() != null) throw err(HttpStatus.CONFLICT, name + ": entry and exit are already recorded");
            if (a.getCheckInAt() != null && java.time.Duration.between(a.getCheckInAt(), now).toSeconds() < 60)
                throw err(HttpStatus.CONFLICT, name + " checked in a moment ago. Scan again when they leave.");
            a.setCheckOutAt(now); a.setMarkedBy(spoc.getId()); attendance.save(a);
            log(spoc, "ATTENDANCE_EXIT", e, "IN", "OUT:" + student.getEmail(), null);
            syncContribution(e, a, spoc.getId());
            return Map.of("studentEmail", student.getEmail(), "name", name, "status", AttendanceStatus.PRESENT, "step", "OUT");
        }
        Attendance a = existing.orElseGet(Attendance::new);
        a.setEvent(e); a.setStudent(student); a.setStatus(AttendanceStatus.PRESENT); a.setMethod(AttendanceMethod.QR);
        a.setMarkedBy(spoc.getId()); a.setMarkedAt(now); a.setCheckInAt(now); a.setCheckOutAt(null); attendance.save(a);
        log(spoc, "ATTENDANCE_QR", e, existing.map(x -> x.getStatus().name()).orElse(null), "PRESENT:" + student.getEmail(), null);
        return Map.of("studentEmail", student.getEmail(), "name", name, "status", AttendanceStatus.PRESENT, "step", "IN");
    }

    // ---------------- manual (walk-ins and corrections) ----------------

    @Transactional
    public Map<String, Object> manual(User actor, Long eventId, String email, AttendanceStatus status, String reason) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() != EventStatus.ONGOING && e.getStatus() != EventStatus.COMPLETED)
            throw err(HttpStatus.CONFLICT, "Attendance is not open");
        if (status == null) throw err(HttpStatus.BAD_REQUEST, "Status is required");
        String why = reason == null || reason.isBlank() ? (status == AttendanceStatus.PRESENT ? "Marked present" : "Marked absent") : reason.trim();   // no reason needed: just present or absent
        User student = users.findByEmail(email == null ? "" : email.trim().toLowerCase())
                .orElseThrow(() -> err(HttpStatus.NOT_FOUND, "No user with that email"));
        if (student.getRole() != Role.STUDENT) throw err(HttpStatus.BAD_REQUEST, "Only students can be marked");
        var app = applications.findByEventAndStudent(e, student).orElse(null);
        boolean walkIn = app == null || app.getStatus() != ApplicationStatus.SELECTED;
        var existing = attendance.findByEventAndStudent(e, student);
        Attendance a = existing.orElseGet(Attendance::new);
        String before = existing.map(x -> x.getStatus().name()).orElse(null);
        a.setEvent(e); a.setStudent(student); a.setStatus(status); a.setMethod(AttendanceMethod.MANUAL);
        a.setMarkedBy(actor.getId()); a.setMarkedAt(Instant.now()); a.setEditReason(why);
        if (status == AttendanceStatus.PRESENT) {           // an official vouches for the whole visit: entry and exit
            if (a.getCheckInAt() == null) a.setCheckInAt(Instant.now());
            a.setCheckOutAt(Instant.now());
        } else a.setCheckOutAt(null);
        attendance.save(a);
        log(actor, walkIn ? "ATTENDANCE_WALKIN" : "ATTENDANCE_EDIT", e, before, status + ":" + student.getEmail(), why);
        syncContribution(e, a, actor.getId());
        return Map.of("studentEmail", student.getEmail(), "status", status, "walkIn", walkIn);
    }

    /** Record the exit of a student who checked in but left without scanning out. */
    @Transactional
    public Map<String, Object> checkout(User actor, Long eventId, String email, String reason) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() != EventStatus.ONGOING && e.getStatus() != EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "Attendance is not open");
        User student = users.findByEmail(email == null ? "" : email.trim().toLowerCase()).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "No user with that email"));
        Attendance a = attendance.findByEventAndStudent(e, student).orElseThrow(() -> err(HttpStatus.CONFLICT, "This student has not checked in"));
        if (a.getStatus() != AttendanceStatus.PRESENT) throw err(HttpStatus.CONFLICT, "This student has not checked in");
        if (a.getCheckOutAt() != null) throw err(HttpStatus.CONFLICT, "Exit is already recorded");
        String why = reason == null || reason.isBlank() ? "Exit marked by staff" : reason.trim();
        a.setCheckOutAt(Instant.now()); a.setMarkedBy(actor.getId()); a.setEditReason(why); attendance.save(a);
        log(actor, "ATTENDANCE_EXIT_MANUAL", e, "IN", "OUT:" + student.getEmail(), why);
        syncContribution(e, a, actor.getId());
        return Map.of("studentEmail", student.getEmail(), "step", "OUT");
    }

    /** SPOC/SPEAKER view: every selected student plus anyone else with a record. */
    public List<Map<String, Object>> roster(User viewer, Long eventId) {
        Event e = event(eventId);
        if (viewer.getRole() != Role.MODERATOR) requireRole(e, viewer, EventRoleType.SPOC, EventRoleType.SPEAKER);
        Map<Long, Map<String, Object>> rows = new LinkedHashMap<>();
        for (var app : applications.findByEvent(e)) if (app.getStatus() == ApplicationStatus.SELECTED) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("email", app.getStudent().getEmail()); r.put("name", profileRepo.findByUser(app.getStudent()).map(StudentProfile::getName).orElse(null)); r.put("selected", true); r.put("status", null); r.put("method", null);
            rows.put(app.getStudent().getId(), r);
        }
        for (var a : attendance.findByEvent(e)) {
            var r = rows.computeIfAbsent(a.getStudent().getId(), k -> {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("email", a.getStudent().getEmail()); x.put("name", profileRepo.findByUser(a.getStudent()).map(StudentProfile::getName).orElse(null)); x.put("selected", false); return x; });
            r.put("status", a.getStatus()); r.put("method", a.getMethod()); r.put("reason", a.getEditReason());
            r.put("checkInAt", a.getCheckInAt()); r.put("checkOutAt", a.getCheckOutAt());
        }
        return new ArrayList<>(rows.values());
    }
}
