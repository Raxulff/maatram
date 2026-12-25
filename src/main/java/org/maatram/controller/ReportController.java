package org.maatram.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Office reports: summary numbers, per-event and per-college tables, and CSV downloads. */
@RestController
@RequestMapping("/api/office/reports")
@PreAuthorize("hasRole('MODERATOR')")
public class ReportController {
    private final StudentProfileRepository profiles;
    private final ContributionRepository contributions;
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final AttendanceRepository attendance;
    private final ObjectMapper mapper;
    @org.springframework.beans.factory.annotation.Autowired private CollegeRepository collegeRepo;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.SpocService spocService;

    public ReportController(StudentProfileRepository profiles, ContributionRepository contributions, EventRepository events,
                            EventApplicationRepository applications, AttendanceRepository attendance, ObjectMapper mapper) {
        this.profiles = profiles; this.contributions = contributions; this.events = events;
        this.applications = applications; this.attendance = attendance; this.mapper = mapper;
    }

    private static String norm(String v) { return org.maatram.service.Names.key(v); }
    /** Every student who counts: deleted accounts, the demo tour and guests of a practice run do not. */
    private List<StudentProfile> students() { return profiles.findAll().stream().filter(p -> !org.maatram.service.Who.hidden(p.getUser())).toList(); }

    // ---------- overview ----------
    @GetMapping("/overview")
    public Map<String, Object> overview() {
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, Long> students = new LinkedHashMap<>();
        List<StudentProfile> all = students();
        students.put("total", (long) all.size());
        for (ProfileStatus s : ProfileStatus.values()) students.put(s.name().toLowerCase(), all.stream().filter(p -> p.getStatus() == s).count());
        out.put("students", students);

        Map<String, Long> volunteering = new LinkedHashMap<>();
        Map<String, Long> seedsByArea = new LinkedHashMap<>();
        for (StudentProfile p : all) {
            if (p.getVolunteeringType() != null) volunteering.merge(p.getVolunteeringType().name(), 1L, Long::sum);
            if (p.getVolunteeringType() == VolunteeringType.PALM_SEED && p.getVolunteeringDetails() != null) {
                try {
                    JsonNode areas = mapper.readTree(p.getVolunteeringDetails()).path("areas");
                    for (JsonNode a : areas) seedsByArea.merge(a.path("area").asText(), a.path("seeds").asLong(), Long::sum);
                } catch (Exception ignored) { }
            }
        }
        out.put("volunteering", volunteering);
        out.put("palmSeedsByArea", seedsByArea);

        Map<String, Long> contribs = new LinkedHashMap<>();
        for (ContributionStatus s : ContributionStatus.values()) contribs.put(s.name().toLowerCase(), (long) contributions.findByStatus(s).size());
        out.put("contributions", contribs);
        Map<String, Long> byCat = new LinkedHashMap<>();
        for (ContributionCategory c : ContributionCategory.values()) byCat.put(c.name(), 0L);
        for (Contribution c : contributions.findByStatus(ContributionStatus.VERIFIED)) byCat.merge(c.getCategory().name(), 1L, Long::sum);
        out.put("contributionsByCategory", byCat);

        Map<String, Long> ev = new LinkedHashMap<>();
        for (EventStatus s : EventStatus.values()) ev.put(s.name(), 0L);
        for (Event e : events.real()) ev.merge(e.getStatus().name(), 1L, Long::sum);
        out.put("events", ev);
        return out;
    }

    // ---------- per event ----------
    private List<Map<String, Object>> eventRows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Event e : events.real()) {
            Map<ApplicationStatus, Long> byStatus = new EnumMap<>(ApplicationStatus.class);
            long accepted = 0;
            for (EventApplication a : applications.findByEvent(e)) {
                byStatus.merge(a.getStatus(), 1L, Long::sum);
                if (a.getResponse() == ApplicationResponse.ACCEPTED) accepted++;
            }
            Map<AttendanceStatus, Long> att = new EnumMap<>(AttendanceStatus.class);
            for (Attendance a : attendance.findByEvent(e)) att.merge(a.getStatus(), 1L, Long::sum);
            long selected = byStatus.getOrDefault(ApplicationStatus.SELECTED, 0L);
            long present = att.getOrDefault(AttendanceStatus.PRESENT, 0L);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", e.getId()); r.put("title", e.getTitle()); r.put("venue", e.shownVenue()); r.put("status", e.getStatus());
            r.put("startAt", e.getStartAt()); r.put("capacity", e.getCapacity()); r.put("buffer", e.getBuffer());
            r.put("accepted", accepted); r.put("selected", selected);
            r.put("waitlisted", byStatus.getOrDefault(ApplicationStatus.WAITLISTED, 0L));
            r.put("notSelected", byStatus.getOrDefault(ApplicationStatus.NOT_SELECTED, 0L));
            r.put("present", present); r.put("absent", att.getOrDefault(AttendanceStatus.ABSENT, 0L));
            r.put("late", att.getOrDefault(AttendanceStatus.LATE, 0L)); r.put("excused", att.getOrDefault(AttendanceStatus.EXCUSED, 0L));
            r.put("attendanceRate", selected == 0 ? null : Math.round(present * 1000.0 / selected) / 10.0);
            rows.add(r);
        }
        rows.sort(Comparator.comparing((Map<String, Object> m) -> (Instant) m.get("startAt")).reversed());
        return rows;
    }

    @GetMapping("/events")
    public List<Map<String, Object>> eventReport() { return eventRows(); }

    // ---------- per college ----------
    private List<Map<String, Object>> collegeRows() {
        Map<String, Map<String, Object>> by = new TreeMap<>();
        for (StudentProfile p : students()) {
            String key = norm(p.getCollege());
            Map<String, Object> r = by.computeIfAbsent(key, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("college", p.getCollege().trim()); m.put("students", 0L); m.put("verified", 0L); return m; });
            r.put("students", (Long) r.get("students") + 1);
            if (p.getStatus() == ProfileStatus.VERIFIED) r.put("verified", (Long) r.get("verified") + 1);
        }
        return new ArrayList<>(by.values());
    }

    @GetMapping("/colleges")
    public List<Map<String, Object>> collegeReport() { return collegeRows(); }

    private Map<String, String> zoneByCollege() {
        Map<String, String> m = new HashMap<>();
        for (College c : collegeRepo.findAll()) m.put(norm(c.getName()), c.getZone());
        return m;
    }

    // ---------- students by batch and by zone ----------
    @GetMapping("/students-summary")
    public Map<String, Object> studentsSummary() {
        Map<String, String> zones = zoneByCollege();
        Map<String, Map<String, Long>> byBatch = new TreeMap<>(), byZone = new TreeMap<>();
        long total = 0, verified = 0, pending = 0, samples = 0, listed = 0;
        for (StudentProfile p : students()) {
            total++; if (org.maatram.service.Who.sample(p.getUser())) samples++; if (org.maatram.service.Who.listed(p.getUser())) listed++;
            boolean v = p.getStatus() == ProfileStatus.VERIFIED, w = p.getStatus() == ProfileStatus.PENDING;
            if (v) verified++; if (w) pending++;
            String batch = p.getBatchStart() == null ? "Not given" : p.getBatchStart() + "-" + p.getBatchEnd();
            String zone = zones.getOrDefault(norm(p.getCollege()), "Other");
            for (Map<String, Long> m : List.of(byBatch.computeIfAbsent(batch, x -> new LinkedHashMap<>()), byZone.computeIfAbsent(zone, x -> new LinkedHashMap<>()))) {
                m.merge("students", 1L, Long::sum); m.merge("verified", v ? 1L : 0L, Long::sum); m.merge("pending", w ? 1L : 0L, Long::sum);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total); out.put("verified", verified); out.put("pending", pending);
        out.put("samples", samples); out.put("listed", listed); out.put("signedUp", total - samples - listed);      // which of these are real people
        out.put("byBatch", byBatch); out.put("byZone", byZone);
        return out;
    }

    // ---------- one event in detail: selected, buffer (waitlist), not selected, declined, removed ----------
    private List<Map<String, Object>> roster(Event e) {
        Map<String, String> zones = zoneByCollege();
        Set<Long> spocs = spocService.spocUserIds(e);
        Map<Long, AttendanceStatus> att = new HashMap<>();
        for (Attendance a : attendance.findByEvent(e)) att.put(a.getStudent().getId(), a.getStatus());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (EventApplication a : applications.findByEvent(e)) {
            StudentProfile p = profiles.findByUser(a.getStudent()).orElse(null);
            String group = a.getResponse() == ApplicationResponse.DECLINED && a.getStatus() != ApplicationStatus.SELECTED ? "DECLINED" : a.getStatus().name();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("group", group); r.put("rank", a.getPriorityRank());
            r.put("name", p == null ? "Student" : p.getName()); r.put("college", p == null ? "" : p.getCollege());
            r.put("zone", p == null ? "" : zones.getOrDefault(norm(p.getCollege()), ""));
            r.put("batch", p == null || p.getBatchStart() == null ? "" : p.getBatchStart() + "-" + p.getBatchEnd());
            r.put("eagerness", a.getEagerness()); r.put("source", a.getSource());
            r.put("spoc", spocs.contains(a.getStudent().getId())); r.put("attendance", att.get(a.getStudent().getId()));
            rows.add(r);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> List.of("SELECTED", "WAITLISTED", "APPLIED", "NOT_SELECTED", "DECLINED", "WITHDRAWN", "REMOVED").indexOf((String) r.get("group")))
                .thenComparing(r -> r.get("rank") == null ? Integer.MAX_VALUE : (Integer) r.get("rank")));
        return rows;
    }

    @GetMapping("/events/{id}")
    public Map<String, Object> eventDetail(@PathVariable Long id) {
        Event e = events.findById(id).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "This volunteering does not exist any more"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", e.getId()); out.put("title", e.getTitle()); out.put("status", e.getStatus()); out.put("startAt", e.getStartAt());
        out.put("capacity", e.getCapacity()); out.put("buffer", e.getBuffer()); out.put("zone", e.getZone()); out.put("venue", e.shownVenue());
        out.put("rows", roster(e));
        return out;
    }

    @GetMapping("/events/{id}.csv")
    public ResponseEntity<byte[]> eventCsv(@PathVariable Long id) {
        Event e = events.findById(id).orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND, "This volunteering does not exist any more"));
        StringBuilder sb = new StringBuilder(line("Volunteering", e.getTitle()) + line("Status", e.getStatus()) + line()
                + line("List", "Rank", "Name", "College", "Zone", "Batch", "Eagerness", "SPOC", "Attendance", "Added by"));
        Map<String, String> label = Map.of("SELECTED", "Selected", "WAITLISTED", "Waiting list", "APPLIED", "Applied", "NOT_SELECTED", "Not selected",
                "DECLINED", "Declined", "WITHDRAWN", "Withdrawn", "REMOVED", "Removed");
        for (Map<String, Object> r : roster(e))
            sb.append(line(label.getOrDefault((String) r.get("group"), (String) r.get("group")), r.get("rank"), r.get("name"), r.get("college"), r.get("zone"), r.get("batch"),
                    r.get("eagerness"), Boolean.TRUE.equals(r.get("spoc")) ? "SPOC" : "", r.get("attendance"), r.get("source")));
        return csv("maatram-volunteering-" + e.getId() + ".csv", sb.toString());
    }

    // ---------- CSV ----------
    /** Quotes a cell, and neutralises spreadsheet formulas (=, +, -, @) so exported text cannot run in Excel. */
    static String cell(Object v) {
        String s = v == null ? "" : v.toString();
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
    private static String line(Object... cells) {
        StringJoiner j = new StringJoiner(",");
        for (Object c : cells) j.add(cell(c));
        return j + "\r\n";
    }
    private ResponseEntity<byte[]> csv(String name, String body) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(("\uFEFF" + body).getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/events.csv")
    public ResponseEntity<byte[]> eventsCsv() {
        StringBuilder sb = new StringBuilder(line("Volunteering", "Venue", "Status", "Start", "Seats", "Extra on the waiting list", "Said yes", "Selected",
                "Waitlisted", "Not selected", "Present", "Absent", "Late", "Excused", "Attendance %"));
        for (Map<String, Object> r : eventRows())
            sb.append(line(r.get("title"), r.get("venue"), r.get("status"), r.get("startAt"), r.get("capacity"), r.get("buffer"), r.get("accepted"),
                    r.get("selected"), r.get("waitlisted"), r.get("notSelected"), r.get("present"), r.get("absent"), r.get("late"), r.get("excused"), r.get("attendanceRate")));
        return csv("maatram-volunteering.csv", sb.toString());
    }

    /** One row per event, the same columns as events.csv, as an Excel sheet. */
    @GetMapping("/events.xlsx")
    public ResponseEntity<byte[]> eventsXlsx() {
        org.maatram.service.Excel x = new org.maatram.service.Excel();
        org.maatram.service.Excel.Table t = x.table("Volunteering", "Maatram volunteering", "Volunteering", "Venue", "Status", "Start", "Seats", "Extra on the waiting list", "Said yes", "Selected",
                "Waitlisted", "Not selected", "Present", "Absent", "Late", "Excused", "Attendance %");
        for (Map<String, Object> r : eventRows())
            t.row(r.get("title"), r.get("venue"), String.valueOf(r.get("status")), r.get("startAt"), r.get("capacity"), r.get("buffer"), r.get("accepted"),
                    r.get("selected"), r.get("waitlisted"), r.get("notSelected"), r.get("present"), r.get("absent"), r.get("late"), r.get("excused"), r.get("attendanceRate"));
        return x.download("maatram-volunteering-" + org.maatram.service.Ist.today() + ".xlsx");
    }

    @GetMapping("/students.csv")
    public ResponseEntity<byte[]> studentsCsv() {
        Instant sixMonths = Instant.now().minus(180, ChronoUnit.DAYS);
        StringBuilder sb = new StringBuilder(line("Name", "Email", "College", "Branch", "Degree", "Volunteering", "Profile status",
                "Verified contributions", "Volunteering attended", "No-shows (6 months)"));
        for (StudentProfile p : students()) {
            long verified = contributions.findByStudent(p.getUser()).stream().filter(c -> c.getStatus() == ContributionStatus.VERIFIED).count();
            long attended = attendance.findAll().stream().filter(a -> a.getStudent().getId().equals(p.getUser().getId()) && a.completed() && !a.getEvent().practice()).count();
            long noShows = attendance.countByStudentAndStatusAndMarkedAtAfter(p.getUser(), AttendanceStatus.ABSENT, sixMonths);
            sb.append(line(p.getName(), p.getUser().getEmail(), p.getCollege(), p.getBranch(), p.getDegree(), p.getVolunteeringType(), p.getStatus(),
                    verified, attended, noShows));
        }
        return csv("maatram-students.csv", sb.toString());
    }

    @GetMapping("/colleges.csv")
    public ResponseEntity<byte[]> collegesCsv() {
        StringBuilder sb = new StringBuilder(line("College", "Students", "Verified students"));
        for (Map<String, Object> r : collegeRows()) sb.append(line(r.get("college"), r.get("students"), r.get("verified")));
        return csv("maatram-colleges.csv", sb.toString());
    }
}
