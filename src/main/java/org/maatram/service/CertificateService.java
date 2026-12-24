package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.*;

/**
 * A certificate for everybody who was present at a finished volunteering. Its number is kept with the attendance, so the
 * QR on the paper leads to a page that says whether it is real, for as long as the attendance stands. The phone draws the
 * PDF itself from what is sent here.
 */
@Service
public class CertificateService {
    /** No letters and digits that look alike. */
    private static final String SIGNS = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private final SecureRandom random = new SecureRandom();
    private final EventRepository events; private final AttendanceRepository attendance; private final StudentProfileRepository profiles; private final UserRepository users;

    public CertificateService(EventRepository events, AttendanceRepository attendance, StudentProfileRepository profiles, UserRepository users) {
        this.events = events; this.attendance = attendance; this.profiles = profiles; this.users = users;
    }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private String number() { StringBuilder s = new StringBuilder(); for (int i = 0; i < 10; i++) s.append(SIGNS.charAt(random.nextInt(SIGNS.length()))); return s.toString(); }

    public static double hours(Event e) { return Math.round(Duration.between(e.getStartAt(), e.getEndAt()).toMinutes() / 6.0) / 10.0; }

    private Map<String, Object> paper(Event e, Attendance a, StudentProfile p, String lead) {
        if (a.getCertificate() == null) { a.setCertificate(number()); attendance.save(a); }
        Map<String, Object> m = seen(e, a, p);
        m.put("number", a.getCertificate()); m.put("venue", e.homeVisit() ? null : e.getVenue()); m.put("lead", lead);
        return m;
    }
    /** What everybody may see who has the paper in hand. */
    private static Map<String, Object> seen(Event e, Attendance a, StudentProfile p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.getName()); m.put("college", p.getUser() != null && Who.guest(p.getUser()) ? null : p.getCollege()); m.put("title", e.homeVisit() ? "Home visit" : e.getTitle()); m.put("kind", EventKinds.of(e));
        m.put("startAt", e.getStartAt()); m.put("endAt", e.getEndAt()); m.put("hours", hours(e));
        m.put("sample", e.practice() || (p.getUser() != null && Who.sample(p.getUser())));                 // a practice run or a made-up student: never a real certificate
        return m;
    }
    /** The zone in-charge who ran it, when they have written their name in Settings. */
    private String lead(Event e) {
        return users.officials().stream().filter(u -> u.getRole() == Role.ZONE_INCHARGE && u.getStaffStatus() == null && !DemoService.isDemo(u.getEmail()) && u.getOfficialName() != null
                && e.getZone() != null && !e.getZone().isBlank() && EventZones.forZone(e.getZone(), u.getZone())).map(User::getOfficialName).findFirst().orElse(null);
    }

    @Transactional
    public Map<String, Object> mine(User student, Long eventId) {
        Event e = events.findById(eventId).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more"));
        Attendance a = attendance.findByEventAndStudent(e, student).filter(Attendance::completed).orElseThrow(() -> err(HttpStatus.FORBIDDEN, "Only students who were present have a certificate"));
        if (e.getStatus() != EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "Your certificate is ready when the volunteering is finished");
        return paper(e, a, profiles.findByUser(student).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Profile not found")), lead(e));
    }
    /** For the in-charge: everybody who came, to print them all at once. */
    @Transactional
    public List<Map<String, Object>> all(Event e) {
        if (e.getStatus() != EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "Certificates are ready when the volunteering is finished");
        List<Attendance> came = attendance.findByEvent(e).stream().filter(Attendance::completed).toList();
        Map<Long, StudentProfile> who = new HashMap<>();
        if (!came.isEmpty()) for (StudentProfile p : profiles.findByUserIn(came.stream().map(Attendance::getStudent).toList())) who.put(p.getUser().getId(), p);
        String lead = lead(e);
        return came.stream().filter(a -> who.containsKey(a.getStudent().getId()) && !a.getStudent().getEmail().endsWith(Who.DELETED)).sorted(Comparator.comparing(a -> who.get(a.getStudent().getId()).getName().toLowerCase()))
                .map(a -> paper(e, a, who.get(a.getStudent().getId()), lead)).toList();
    }
    /** Is this certificate real? Open to everybody. */
    @Transactional(readOnly = true)
    public Map<String, Object> check(String typed) {
        String n = typed == null ? "" : typed.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        Attendance a = n.length() != 10 ? null : attendance.findByCertificate(n).orElse(null);
        StudentProfile p = a == null ? null : profiles.findByUser(a.getStudent()).orElse(null);
        if (p == null || a.getEvent().getStatus() != EventStatus.COMPLETED || !a.completed() || a.getStudent().getEmail().endsWith(Who.DELETED)) return Map.of("real", false);
        Map<String, Object> m = seen(a.getEvent(), a, p);
        m.put("real", true); m.put("number", n);
        return m;
    }
}
