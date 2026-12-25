package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Attendance at the venue. One mark is enough: present or absent. Three easy ways to become present:
 * the student scans the QR the in-charge shows (or types its 4 digits), the in-charge scans the student's own QR,
 * or the in-charge taps Present next to the name. Marking somebody twice is never an error.
 */
@Service
public class AttendanceService {
    private static final Set<Role> ASSIGNERS = Set.of(Role.MODERATOR, Role.ANCHOR, Role.ZONE_INCHARGE, Role.SITE_INCHARGE);

    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final EventRoleRepository roles;
    private final AttendanceRepository attendance;
    private final ContributionRepository contributions;
    private final UserRepository users;
    private final AuditLogRepository audit;
    private final NotificationRepository notifications;
    private final AttendanceCodes codes;
    @org.springframework.beans.factory.annotation.Autowired private StudentProfileRepository profileRepo;

    public AttendanceService(EventRepository events, EventApplicationRepository applications, EventRoleRepository roles,
                             AttendanceRepository attendance, ContributionRepository contributions, UserRepository users,
                             AuditLogRepository audit, NotificationRepository notifications, AttendanceCodes codes) {
        this.events = events; this.applications = applications; this.roles = roles; this.attendance = attendance;
        this.contributions = contributions; this.users = users; this.audit = audit; this.notifications = notifications; this.codes = codes;
    }

    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private Event event(Long id) { return events.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more")); }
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
        throw err(HttpStatus.FORBIDDEN, "Only the zone in-charge of this volunteering or the office can do this");
    }
    private void requireRole(Event e, User u, EventRoleType... any) {
        if (u.getRole() == Role.MODERATOR) return;                      // the office can always take attendance
        // the zone in-charge of the event's zone takes attendance at the venue
        if (u.getRole() == Role.ZONE_INCHARGE && u.getZone() != null && EventZones.forZone(e.getZone(), u.getZone())) return;
        boolean stillSelected = applications.findByEventAndStudent(e, u).map(a -> a.getStatus() == ApplicationStatus.SELECTED).orElse(false);
        if (stillSelected) for (EventRoleType t : any) if (roles.existsByEventAndUserAndRole(e, u, t)) return;
        throw err(HttpStatus.FORBIDDEN, "You do not have the role for this volunteering");
    }
    @org.springframework.beans.factory.annotation.Autowired private CollegeIndex collegeIndex;
    /** Who may hand out roles at this event: the office, the zone in-charge of its zone, or an anchor whose college is in its zone. */
    private void requireAssigner(Event e, User actor) {
        if (!ASSIGNERS.contains(actor.getRole())) throw err(HttpStatus.FORBIDDEN, "You cannot give roles for a volunteering");
        if (actor.getRole() == Role.MODERATOR) return;
        String zone = actor.getRole() == Role.ZONE_INCHARGE ? actor.getZone() : collegeIndex.zoneOf(actor.getCollege());
        if (zone != null && EventZones.forZone(e.getZone(), zone)) return;
        throw err(HttpStatus.FORBIDDEN, "This volunteering is outside your zone");
    }
    private static final java.time.ZoneId IST = java.time.ZoneId.of("Asia/Kolkata");

    // ---------------- per-event roles ----------------

    @Transactional
    public EventRoleAssignment assign(User actor, Long eventId, String email, EventRoleType type) {
        if (type == null) throw err(HttpStatus.BAD_REQUEST, "Role must be SPOC or SPEAKER");
        Event e = event(eventId); requireAssigner(e, actor);
        if (e.getStatus() == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "This volunteering is finished");
        User u = users.findByEmail(email == null ? "" : email.trim().toLowerCase())
                .orElseThrow(() -> err(HttpStatus.NOT_FOUND, "No user with that email. They must sign in once first."));
        boolean selected = applications.findByEventAndStudent(e, u).map(a -> a.getStatus() == ApplicationStatus.SELECTED).orElse(false);
        if (u.getRole() != Role.STUDENT || !selected) throw err(HttpStatus.BAD_REQUEST, "Only a student with a seat here can be its " + type);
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
        // the zone in-charge takes attendance at every event of their zone, the office everywhere
        boolean office = u.getRole() == Role.MODERATOR;
        if (office || (u.getRole() == Role.ZONE_INCHARGE && u.getZone() != null))
            for (Event e : events.real()) {
                boolean recent = e.getStatus() == EventStatus.ALLOCATED || e.getStatus() == EventStatus.ONGOING
                        || (e.getStatus() == EventStatus.COMPLETED && e.getEndAt() != null && e.getEndAt().isAfter(Instant.now().minus(Duration.ofDays(14))));
                if (!recent || !(office || EventZones.forZone(e.getZone(), u.getZone()))) continue;
                var m = byEvent.computeIfAbsent(e.getId(), k -> { Map<String, Object> x = new LinkedHashMap<>(); x.put("event", e); x.put("roles", new ArrayList<String>()); return x; });
                @SuppressWarnings("unchecked") var list = (List<String>) m.get("roles");
                list.add(u.getRole().name());
            }
        return new ArrayList<>(byEvent.values());
    }

    // ---------------- open / complete ----------------

    @Transactional
    public Event open(User actor, Long eventId) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() == EventStatus.ONGOING) return e;
        if (e.getStatus() != EventStatus.ALLOCATED) throw err(HttpStatus.CONFLICT, "Attendance can open only after the seats are given");
        if (e.getStartAt() != null && Instant.now().isBefore(e.getStartAt().minus(Duration.ofHours(12))))
            throw err(HttpStatus.CONFLICT, "Attendance opens on the day itself (up to 12 hours before it starts)");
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
        for (var a : applications.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED)
            notifications.save(new Notification(a.getStudent().getId(), "CHECKIN_OPEN", e.getId(),
                    e.getTitle() + " starts at " + Ist.time(e.getStartAt()) + ". When you reach the venue, scan the QR your in-charge shows and you are marked present."));
    }

    @Transactional
    public Map<String, Object> complete(User actor, Long eventId) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "This volunteering is not running now");
        if (!e.practice() && e.getStartAt() != null && Instant.now().isBefore(e.getStartAt())) throw err(HttpStatus.CONFLICT, "The volunteering has not started yet");
        return finish(e, actor.getId());
    }

    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private EventReportService reports;

    /**
     * Completes an ONGOING event: students with a seat but no mark become absent, everyone present gets it as a verified
     * contribution, and the zone in-charges and the office are told the report is ready. A null actor is the system.
     * When nobody was marked at all, attendance was simply not taken: the system never calls a whole group absent for that.
     */
    @Transactional
    public Map<String, Object> finish(Event e, Long actorId) {
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "This volunteering is not running now");
        boolean notTaken = actorId == null && attendance.findByEvent(e).isEmpty();
        int absent = 0, created = 0;
        if (!notTaken) for (var app : applications.findByEvent(e)) {
            if (app.getStatus() != ApplicationStatus.SELECTED) continue;
            if (attendance.findByEventAndStudent(e, app.getStudent()).isEmpty()) {
                Attendance a = new Attendance(); a.setEvent(e); a.setStudent(app.getStudent());
                a.setStatus(AttendanceStatus.ABSENT); a.setMethod(AttendanceMethod.MANUAL); a.setMarkedBy(actorId);
                a.setEditReason("No attendance recorded"); attendance.save(a); absent++;
                notifications.save(new Notification(app.getStudent().getId(), "ABSENT", e.getId(),
                        "You were marked absent for " + e.getTitle() + ". Were you there? Open it and tap I was there."));
            }
        }
        e.setStatus(EventStatus.COMPLETED); events.save(e);
        for (var a : attendance.findByEvent(e)) if (syncContribution(e, a, actorId)) created++;
        asking.remove(e.getId());
        log(actorId, actorId == null ? "EVENT_COMPLETED_AUTO" : "EVENT_COMPLETED", e, "ONGOING", "COMPLETED", notTaken ? "Attendance was not taken" : null);
        if (reports != null && !e.practice()) reports.announceReport(e, notTaken);
        return Map.of("status", e.getStatus(), "markedAbsent", absent, "contributionsCreated", created);
    }

    /** The student wrote how many (seeds, homes, calls): their attended volunteering shows that number. */
    @Transactional
    public void countDone(Event e, User student, Integer count) {
        contributions.findFirstByStudentAndSourceAndTitle(student, ContributionSource.APP_ATTENDANCE, contributionTitle(e)).ifPresent(c -> { c.setCount(count); contributions.save(c); });
    }
    private static String contributionTitle(Event e) { return "Volunteering: " + e.getTitle() + " (#" + e.getId() + ")"; }

    /** After completion: PRESENT -> one VERIFIED APP_ATTENDANCE contribution; any other status withdraws it. */
    private boolean syncContribution(Event e, Attendance a, Long actorId) {
        if (e.getStatus() != EventStatus.COMPLETED || e.practice()) return false;              // a practice run is nobody's volunteering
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
            c.setKind(ContributionKind.CURRENT); c.setCategory(EventKinds.of(e)); c.setYear(c.getDate().getYear()); c.setVerifiedBy(actorId);
            applications.findByEventAndStudent(e, a.getStudent()).ifPresent(app -> c.setCount(app.getReportCount())); c.setVerifiedAt(Instant.now());
            contributions.save(c);
            notifications.save(new Notification(a.getStudent().getId(), "CONTRIBUTION", e.getId(),
                    "Thank you for coming to " + e.getTitle() + "! Your certificate is ready." + (e.homeVisit() ? "" : " Your credits start again, and the next one is for others first.")));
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

    // ---------------- marking present ----------------

    private String nameOf(User student) { return profileRepo.findByUser(student).map(StudentProfile::getName).orElse(student.getEmail()); }
    private boolean hasSeat(Event e, User student) {
        return applications.findByEventAndStudent(e, student).map(a -> a.getStatus() == ApplicationStatus.SELECTED).orElse(false);
    }
    /** One scan is the whole visit. */
    private Attendance present(Event e, User student, Attendance existing, Long by, Instant at) {
        Attendance a = existing == null ? new Attendance() : existing;
        a.setEvent(e); a.setStudent(student); a.setStatus(AttendanceStatus.PRESENT); a.setMethod(AttendanceMethod.QR);
        a.setMarkedBy(by); a.setMarkedAt(Instant.now()); a.setCheckInAt(at); a.setCheckOutAt(at); a.setEditReason(null);
        attendance.save(a); stopAsking(e.getId(), student.getId());
        return a;
    }
    private Map<String, Object> marked(Event e, User student, Attendance a, boolean already) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("result", already ? "ALREADY" : "PRESENT"); m.put("eventId", e.getId()); m.put("title", e.getTitle());
        m.put("studentId", student.getId()); m.put("name", nameOf(student)); m.put("status", AttendanceStatus.PRESENT); m.put("at", a.getCheckInAt());
        return m;
    }

    /** The student's own QR: the phone makes the codes itself from this key, so it works at a venue without internet. */
    public Map<String, Object> ownQr(User student, Long eventId) {
        Event e = event(eventId);
        if (!hasSeat(e, student)) throw err(HttpStatus.FORBIDDEN, "Only students with a seat have a QR");
        if (e.getStatus() != EventStatus.ONGOING && e.getStatus() != EventStatus.ALLOCATED) throw err(HttpStatus.CONFLICT, "Attendance is not open");
        return ownQrOf(e, student);
    }
    private Map<String, Object> ownQrOf(Event e, User student) {
        long now = System.currentTimeMillis();
        return Map.of("eventId", e.getId(), "studentId", student.getId(), "key", codes.ownKey(e.getId(), student.getId()), "step", AttendanceCodes.OWN_STEP,
                "now", now, "token", codes.own(e.getId(), student.getId(), now / AttendanceCodes.OWN_STEP));
    }

    /**
     * The in-charge scans the QR on a student's phone. scannedAt is given when the scan was made without internet and is
     * sent later. Scanning the same student again just says they are present.
     */
    @Transactional
    public Map<String, Object> scan(User staff, Long eventId, String scanned, Instant scannedAt) {
        Event e = event(eventId); requireRole(e, staff, EventRoleType.SPOC);
        Instant now = Instant.now();
        boolean later = scannedAt != null && scannedAt.isBefore(now.plusSeconds(60)) && scannedAt.isAfter(now.minus(Duration.ofHours(48)));
        if (e.getStatus() != EventStatus.ONGOING && !(later && e.getStatus() == EventStatus.COMPLETED)) throw err(HttpStatus.CONFLICT, "Attendance is not open");
        String code = AttendanceCodes.in(scanned);
        if (codes.readVenue(code) != null) throw err(HttpStatus.BAD_REQUEST, "This is the QR for students to scan. Here you scan the QR on a student's phone.");
        var seen = codes.readOwn(code);
        if (seen == null) throw err(HttpStatus.BAD_REQUEST, "This is not a Maatram attendance QR");
        if (seen.eventId() != e.getId()) throw err(HttpStatus.BAD_REQUEST, "This QR is for a different volunteering");
        Instant when = later ? scannedAt : now;
        if (!seen.fresh(AttendanceCodes.OWN_VALID, when.toEpochMilli())) throw err(HttpStatus.GONE, "This QR is too old. Ask the student to open My QR again.");
        User student = users.findById(seen.studentId()).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        if (student.getId().equals(staff.getId())) throw err(HttpStatus.FORBIDDEN, "You cannot mark yourself. Ask the zone in-charge.");
        if (!hasSeat(e, student)) throw err(HttpStatus.CONFLICT, nameOf(student) + " has no seat here. Add them with Add a student.");
        Attendance existing = attendance.findByEventAndStudent(e, student).orElse(null);
        if (existing != null && existing.getStatus() == AttendanceStatus.PRESENT) return marked(e, student, existing, true);
        String before = existing == null ? null : existing.getStatus().name();
        Attendance a = present(e, student, existing, staff.getId(), when);
        log(staff, "ATTENDANCE_QR", e, before, "PRESENT:" + student.getEmail(), later ? "Scanned without internet, sent later" : null);
        syncContribution(e, a, staff.getId());
        return marked(e, student, a, false);
    }

    // ---------------- the student scans the QR at the venue ----------------

    public record CheckIn(String code, String digits, Long eventId, String hold, Double lat, Double lng) {}
    /** Only shown to the in-charge, and only when the phone already shares its place: a scan from this far away is worth a look. */
    static final int FAR_KM = 3;
    private static final int WRONG_TRIES = 8;
    private final Map<Long, long[]> wrongDigits = new ConcurrentHashMap<>();            // student -> [tries, since]
    /** Students without a seat who scanned the QR: event -> student -> when. The in-charge adds them with one tap. */
    private final Map<Long, Map<Long, Instant>> asking = new ConcurrentHashMap<>();
    private void stopAsking(Long eventId, Long studentId) { var m = asking.get(eventId); if (m != null) m.remove(studentId); }

    private Event scannedEvent(User student, CheckIn r) {
        long now = System.currentTimeMillis();
        if (r.hold() != null && !r.hold().isBlank()) {
            var h = codes.readHold(r.hold());
            if (h == null || !h.fresh(AttendanceCodes.HOLD_VALID, now)) throw err(HttpStatus.GONE, "That took a little too long. Please scan the QR again.");
            return event(h.eventId());
        }
        if (r.digits() != null && !r.digits().isBlank()) {
            if (r.eventId() == null) throw err(HttpStatus.BAD_REQUEST, "Open the volunteering first, then type the 4 digits");
            Event e = event(r.eventId());
            long[] t = wrongDigits.compute(student.getId(), (k, v) -> v == null || now - v[1] > 600_000 ? new long[]{0, now} : v);
            if (t[0] >= WRONG_TRIES) throw err(HttpStatus.TOO_MANY_REQUESTS, "Too many tries. Show your own QR, or ask the in-charge to tap Present.");
            if (!codes.digitsMatch(e.getId(), r.digits(), now)) { t[0]++; throw err(HttpStatus.BAD_REQUEST, "These digits do not match. Look at the in-charge's phone again."); }
            wrongDigits.remove(student.getId());
            return e;
        }
        String code = AttendanceCodes.in(r.code());
        var seen = codes.readVenue(code);
        if (seen == null) throw err(HttpStatus.BAD_REQUEST, codes.readOwn(code) != null ? "This is a student's own QR. Scan the one the in-charge shows." : "This is not the QR of a Maatram volunteering");
        if (!seen.fresh(AttendanceCodes.VENUE_VALID, now)) throw err(HttpStatus.GONE, "This QR has changed. Point your phone at it again.");
        return event(seen.eventId());
    }

    /** Before signing in: remembers that the QR was scanned in time, so signing in slowly makes nobody late. */
    public Map<String, Object> hold(String scanned) {
        long now = System.currentTimeMillis();
        var seen = codes.readVenue(AttendanceCodes.in(scanned));
        if (seen == null) throw err(HttpStatus.BAD_REQUEST, "This is not the QR of a Maatram volunteering");
        if (!seen.fresh(AttendanceCodes.VENUE_VALID, now)) throw err(HttpStatus.GONE, "This QR has changed. Point your phone at it again.");
        Event e = event(seen.eventId());
        return Map.of("hold", codes.hold(e.getId(), now), "title", e.homeVisit() ? "Home visit" : e.getTitle(), "until", now + AttendanceCodes.HOLD_VALID);
    }

    /** The student marks themselves present with the QR at the venue, its 4 digits, or a hold from before signing in. */
    @Transactional
    public Map<String, Object> checkIn(User student, CheckIn r) {
        Event e = scannedEvent(student, r);
        Attendance existing = attendance.findByEventAndStudent(e, student).orElse(null);
        if (existing != null && existing.getStatus() == AttendanceStatus.PRESENT) return marked(e, student, existing, true);
        if (e.getStatus() == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, e.getTitle() + " is already finished. Ask your zone in-charge to mark you.");
        if (e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "Attendance is not open yet");
        if (!hasSeat(e, student)) {
            asking.computeIfAbsent(e.getId(), k -> new ConcurrentHashMap<>()).put(student.getId(), Instant.now());
            return Map.of("result", "ASKED", "eventId", e.getId(), "title", e.getTitle(), "studentId", student.getId(), "name", nameOf(student));
        }
        String before = existing == null ? null : existing.getStatus().name();
        Attendance a = present(e, student, existing, student.getId(), Instant.now());
        if (r.lat() != null && r.lng() != null && e.getVenueLat() != null && e.getVenueLng() != null) {
            int km = (int) Math.round(AvailabilityService.km(r.lat(), r.lng(), e.getVenueLat(), e.getVenueLng()));
            if (km >= FAR_KM) { a.setFarKm(km); attendance.save(a); }
        }
        log(student, "ATTENDANCE_SELF", e, before, "PRESENT:" + student.getEmail(), r.digits() != null && !r.digits().isBlank() ? "Typed the 4 digits" : "Scanned the QR at the venue");
        return marked(e, student, a, false);
    }

    /** What the in-charge's QR screen needs: who came, who wants to join, and (when asked) the codes of the next half hour. */
    @Transactional(readOnly = true)
    public Map<String, Object> live(User staff, Long eventId, boolean withCodes) {
        Event e = event(eventId); requireRole(e, staff, EventRoleType.SPOC);
        long now = System.currentTimeMillis();
        Set<Long> seats = new HashSet<>();
        for (var a : applications.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED) seats.add(a.getStudent().getId());
        List<Attendance> came = attendance.findByEvent(e).stream().filter(Attendance::completed)
                .sorted(Comparator.comparing(Attendance::getMarkedAt).reversed()).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("now", now); m.put("status", e.getStatus()); m.put("seats", seats.size()); m.put("present", came.size());
        m.put("latest", came.stream().limit(6).map(a -> {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("studentId", a.getStudent().getId()); x.put("name", nameOf(a.getStudent())); x.put("at", a.getCheckInAt()); x.put("farKm", a.getFarKm()); return x; }).toList());
        List<Map<String, Object>> asks = new ArrayList<>();
        var waiting = asking.getOrDefault(e.getId(), Map.of());
        waiting.values().removeIf(t -> t.isBefore(Instant.now().minus(Duration.ofMinutes(40))));
        for (Long id : waiting.keySet()) users.findById(id).ifPresent(u -> {
            var p = profileRepo.findByUser(u).orElse(null);
            asks.add(Map.of("studentId", id, "name", p == null ? u.getEmail() : p.getName(), "college", p == null ? "" : p.getCollege())); });
        m.put("asks", asks);
        if (withCodes) {
            long first = now / AttendanceCodes.VENUE_STEP, firstDigits = now / AttendanceCodes.DIGITS_STEP;
            List<String> list = new ArrayList<>(), digits = new ArrayList<>();
            for (int i = 0; i < 90; i++) list.add(codes.venue(e.getId(), first + i));
            for (int i = 0; i < 16; i++) digits.add(codes.digits(e.getId(), firstDigits + i));
            m.put("codes", Map.of("step", AttendanceCodes.VENUE_STEP, "first", first, "list", list, "digitsStep", AttendanceCodes.DIGITS_STEP, "digitsFirst", firstDigits, "digits", digits));
        }
        return m;
    }

    /** The in-charge says no to somebody who came without a seat. Nothing is recorded against them. */
    public void dismissAsk(User staff, Long eventId, Long studentId) { requireOfficial(event(eventId), staff); stopAsking(eventId, studentId); }

    /** Someone came without a seat: find them by name or mobile number. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> find(User staff, Long eventId, String q) {
        Event e = event(eventId); requireOfficial(e, staff);
        String word = q == null ? "" : q.trim().toLowerCase(), number = word.replaceAll("\\D", "");
        if (word.length() < 3) return List.of();
        Set<Long> here = new HashSet<>();
        for (var a : applications.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED) here.add(a.getStudent().getId());
        for (var a : attendance.findByEvent(e)) here.add(a.getStudent().getId());
        List<Map<String, Object>> out = new ArrayList<>();
        for (StudentProfile p : profileRepo.search("%" + word + "%", number.length() >= 4 ? "%" + number + "%" : "-", org.springframework.data.domain.PageRequest.of(0, 20))) {
            if (here.contains(p.getUser().getId()) || p.getUser().getRole() != Role.STUDENT || out.size() == 8) continue;
            String phone = p.getPhone() == null ? "" : p.getPhone();
            out.add(Map.of("studentId", p.getUser().getId(), "name", p.getName(), "college", p.getCollege(), "phoneEnd", phone.length() < 4 ? "" : phone.substring(phone.length() - 4)));
        }
        return out;
    }

    // ---------------- the student's day ----------------

    /** Today's volunteering for the card on every page of the student: when, where, am I marked, and my own QR for later. */
    @Transactional
    public Map<String, Object> today(User student) {
        Instant now = Instant.now();
        java.time.LocalDate today = Ist.today();
        Map<Long, Attendance> mine = new HashMap<>();
        for (Attendance a : attendance.findByStudent(student)) mine.put(a.getEvent().getId(), a);
        List<Map<String, Object>> items = new ArrayList<>();
        Set<Long> done = new HashSet<>();
        for (EventApplication app : applications.findByStudent(student)) {
            Event e = app.getEvent();
            if (app.getStatus() != ApplicationStatus.SELECTED) continue;
            done.add(e.getId());
            addToday(items, e, app, mine.get(e.getId()), student, now, today);
        }
        for (Attendance a : mine.values())                      // added at the venue without a seat
            if (!done.contains(a.getEvent().getId()) && a.completed()) addToday(items, a.getEvent(), null, a, student, now, today);
        items.sort(Comparator.comparing(m -> (Instant) m.get("startAt")));
        return Map.of("now", now.toEpochMilli(), "items", items);
    }
    private void addToday(List<Map<String, Object>> out, Event e, EventApplication app, Attendance a, User student, Instant now, java.time.LocalDate today) {
        boolean open = e.getStatus() == EventStatus.ONGOING;
        boolean later = e.getStatus() == EventStatus.ALLOCATED && Ist.date(e.getStartAt()).equals(today);
        boolean over = e.getStatus() == EventStatus.COMPLETED && e.getEndAt().isAfter(now.minus(EventService.DETAILS_AFTER));
        if (!open && !later && !over) return;
        Map<String, Object> m = new LinkedHashMap<>();
        HomeVisitService.Place place = e.homeVisit() ? homeVisits.placeFor(e, app, student) : null;       // the address of a home only after "I'm coming", and only until the visit is over
        m.put("id", e.getId()); m.put("title", e.getTitle()); m.put("venue", place != null ? place.venue() : e.getVenue()); m.put("locationLink", place != null ? place.link() : e.getLocationLink()); m.put("home", e.homeVisit());
        m.put("startAt", e.getStartAt()); m.put("endAt", e.getEndAt()); m.put("status", e.getStatus());
        m.put("opensAt", e.getStartAt().minus(EventAutomation.OPEN_BEFORE));
        m.put("mark", a == null ? null : a.getStatus()); m.put("at", a == null ? null : a.getCheckInAt());
        m.put("confirm", app != null && app.isAwaitingConfirm()); m.put("hasSeat", app != null);
        m.put("detailsFilled", app != null && app.getReportAt() != null); m.put("saidThere", app != null && app.getSaidThereAt() != null);
        if (!over && app != null && (a == null || !a.completed())) m.put("qr", ownQrOf(e, student));
        out.add(m);
    }

    /** Marked absent (or not marked) by mistake: one tap tells the in-charge, who corrects it with one tap. */
    @Transactional
    public Map<String, Object> saidThere(User student, Long eventId) {
        Event e = event(eventId);
        var app = applications.findByEventAndStudent(e, student).orElse(null);
        if (app == null || app.getStatus() != ApplicationStatus.SELECTED) throw err(HttpStatus.FORBIDDEN, "You did not have a seat at this volunteering");
        var a = attendance.findByEventAndStudent(e, student).orElse(null);
        if (a != null && a.completed()) return Map.of("present", true);
        if (e.getStatus() != EventStatus.COMPLETED && e.getStatus() != EventStatus.ONGOING) throw err(HttpStatus.CONFLICT, "This volunteering has not started yet");
        if (e.getEndAt().isBefore(Instant.now().minus(Duration.ofDays(14)))) throw err(HttpStatus.CONFLICT, "This was more than two weeks ago. Please talk to your zone in-charge.");
        if (app.getSaidThereAt() == null) {
            app.setSaidThereAt(Instant.now()); applications.save(app);
            if (!e.practice()) for (User u : notifier.eventOfficials(e)) if (u.getRole() == Role.ZONE_INCHARGE)
                notifications.save(new Notification(u.getId(), "SAID_THERE", e.getId(), nameOf(student) + (e.homeVisit() ? " says the visit is done: " : " says they were at ") + e.getTitle() + ". Open Attendance and tap Present if that is right."));
        }
        return Map.of("present", false, "told", true);
    }
    @org.springframework.beans.factory.annotation.Autowired private Notifier notifier;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private HomeVisitService homeVisits;

    // ---------------- manual (walk-ins and corrections) ----------------

    /**
     * The in-charge taps Present or Absent. A null status takes the mark away again. For somebody without a seat,
     * Absent also just takes the mark away: it must never count as a no-show against them. tappedAt is given when the
     * tap was made without internet and is sent later.
     */
    @Transactional
    public Map<String, Object> manual(User actor, Long eventId, Long studentId, String email, AttendanceStatus status, String reason, Instant tappedAt) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (e.getStatus() != EventStatus.ONGOING && e.getStatus() != EventStatus.COMPLETED)
            throw err(HttpStatus.CONFLICT, "Attendance is not open");
        User student = (studentId != null ? users.findById(studentId) : users.findByEmail(email == null ? "" : email.trim().toLowerCase()))
                .orElseThrow(() -> err(HttpStatus.NOT_FOUND, "No student found"));
        if (student.getRole() != Role.STUDENT) throw err(HttpStatus.BAD_REQUEST, "Only students can be marked");
        boolean walkIn = !hasSeat(e, student);
        var existing = attendance.findByEventAndStudent(e, student);
        String before = existing.map(x -> x.getStatus().name()).orElse(null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("studentId", student.getId()); out.put("studentEmail", student.getEmail()); out.put("name", nameOf(student)); out.put("walkIn", walkIn);
        stopAsking(e.getId(), student.getId());
        if (status == null || (walkIn && status == AttendanceStatus.ABSENT)) {
            existing.ifPresent(a -> { a.setStatus(AttendanceStatus.ABSENT); syncContribution(e, a, actor.getId()); attendance.delete(a); });
            log(actor, "ATTENDANCE_CLEARED", e, before, "NONE:" + student.getEmail(), null);
            out.put("status", null);
            return out;
        }
        String why = reason == null || reason.isBlank() ? (status == AttendanceStatus.PRESENT ? "Marked present" : "Marked absent") : reason.trim();   // no reason needed: just present or absent
        Attendance a = existing.orElseGet(Attendance::new);
        a.setEvent(e); a.setStudent(student); a.setStatus(status); a.setMethod(AttendanceMethod.MANUAL);
        a.setMarkedBy(actor.getId()); a.setMarkedAt(Instant.now()); a.setEditReason(why); a.setFarKm(null);
        Instant now = Instant.now();
        Instant when = tappedAt != null && tappedAt.isBefore(now) && tappedAt.isAfter(now.minus(Duration.ofHours(48))) ? tappedAt : now;
        if (status == AttendanceStatus.PRESENT) { if (a.getCheckInAt() == null) a.setCheckInAt(when); a.setCheckOutAt(a.getCheckInAt()); }
        else a.setCheckOutAt(null);
        attendance.save(a);
        log(actor, walkIn ? "ATTENDANCE_WALKIN" : "ATTENDANCE_EDIT", e, before, status + ":" + student.getEmail(), why);
        syncContribution(e, a, actor.getId());
        out.put("status", status);
        return out;
    }

    /** One tap for everybody who is not marked yet: "everyone else came", or "nobody else came". */
    @Transactional
    public Map<String, Object> markRest(User actor, Long eventId, AttendanceStatus status) {
        Event e = event(eventId); requireOfficial(e, actor);
        if (status == null) throw err(HttpStatus.BAD_REQUEST, "Choose present or absent");
        List<Long> ids = new ArrayList<>();
        for (var app : applications.findByEvent(e))
            if (app.getStatus() == ApplicationStatus.SELECTED && attendance.findByEventAndStudent(e, app.getStudent()).isEmpty()) ids.add(app.getStudent().getId());
        for (Long id : ids) manual(actor, eventId, id, null, status, null, null);
        return Map.of("marked", ids.size(), "studentIds", ids);
    }

    /** The list at the venue: every student with a seat, plus anyone else who came. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> roster(User viewer, Long eventId) {
        Event e = event(eventId);
        requireRole(e, viewer, EventRoleType.SPOC, EventRoleType.SPEAKER);
        boolean official = viewer.getRole() != Role.STUDENT;             // student helpers do not see phone numbers
        List<EventApplication> seats = applications.findByEvent(e).stream().filter(a -> a.getStatus() == ApplicationStatus.SELECTED).toList();
        List<Attendance> marks = attendance.findByEvent(e);
        Set<User> people = new LinkedHashSet<>();
        for (var a : seats) people.add(a.getStudent());
        for (var a : marks) people.add(a.getStudent());
        Map<Long, StudentProfile> profile = new HashMap<>();
        if (!people.isEmpty()) for (StudentProfile p : profileRepo.findByUserIn(people)) profile.put(p.getUser().getId(), p);
        Map<Long, Map<String, Object>> rows = new LinkedHashMap<>();
        java.util.function.Function<User, Map<String, Object>> row = u -> rows.computeIfAbsent(u.getId(), k -> {
            Map<String, Object> r = new LinkedHashMap<>(); StudentProfile p = profile.get(k);
            r.put("studentId", k); r.put("email", u.getEmail()); r.put("name", p == null ? null : p.getName()); r.put("college", p == null ? null : p.getCollege());
            if (official) r.put("phone", p == null ? null : p.getPhone());
            r.put("selected", false); r.put("status", null); r.put("method", null);
            return r; });
        for (var app : seats) {
            var r = row.apply(app.getStudent());
            r.put("selected", true); r.put("details", EventService.reportOf(app)); r.put("saidThere", app.getSaidThereAt() != null);
        }
        for (var a : marks) {
            var r = row.apply(a.getStudent());
            r.put("status", a.getStatus()); r.put("method", a.getMethod()); r.put("reason", a.getEditReason());
            r.put("checkInAt", a.getCheckInAt()); r.put("checkOutAt", a.getCheckOutAt());
            r.put("self", a.getStudent().getId().equals(a.getMarkedBy())); r.put("farKm", a.getFarKm());
        }
        List<Map<String, Object>> out = new ArrayList<>(rows.values());
        out.sort(Comparator.comparing(r -> String.valueOf(r.get("name") == null ? r.get("email") : r.get("name")).toLowerCase()));
        return out;
    }
}
