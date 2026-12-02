package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** What happened at one event: the summary numbers, the report sent after completion, and the Excel downloads. */
@Service
public class EventReportService {
    private static final Logger log = LoggerFactory.getLogger(EventReportService.class);
    private final EventApplicationRepository applications;
    private final AttendanceRepository attendance;
    private final StudentProfileRepository profiles;
    private final NotificationRepository notifications;
    private final Notifier notifier;
    private final MailService mail;

    public EventReportService(EventApplicationRepository applications, AttendanceRepository attendance, StudentProfileRepository profiles,
                              NotificationRepository notifications, Notifier notifier, MailService mail) {
        this.applications = applications; this.attendance = attendance; this.profiles = profiles;
        this.notifications = notifications; this.notifier = notifier; this.mail = mail;
    }

    private record Person(String name, String college, String phone, String email) {}
    private Person person(User u) {
        StudentProfile p = profiles.findByUser(u).orElse(null);
        String email = u.getEmail() == null || u.getEmail().endsWith(".invalid") ? "" : u.getEmail();
        return new Person(p == null ? u.getEmail() : p.getName(), p == null ? "" : p.getCollege(), p == null ? "" : p.getPhone(), email);
    }
    private static String outcome(Attendance a) {
        if (a == null) return "";
        if (a.completed()) return "Attended";
        return switch (a.getStatus()) {
            case PRESENT -> "No exit";
            case ABSENT -> "Absent";
            case LATE -> "Late";
            case EXCUSED -> "Excused";
        };
    }

    /** attended (entry and exit), absent, noExit, walkIns, selected, confirmed, lateDrops, byCollege, noExitNames, absentNames. */
    @Transactional(readOnly = true)
    public Map<String, Object> summary(Event e) {
        List<EventApplication> apps = applications.findByEvent(e);
        Set<Long> selectedIds = new HashSet<>();
        long selected = 0, confirmed = 0, awaiting = 0, lateDrops = 0;
        for (EventApplication a : apps) {
            if (a.getStatus() == ApplicationStatus.SELECTED) { selected++; selectedIds.add(a.getStudent().getId()); }
            if (a.isConfirmed()) confirmed++;
            if (a.isAwaitingConfirm()) awaiting++;
            if (a.isLateDrop()) lateDrops++;
        }
        long attended = 0, absent = 0, noExit = 0, walkIns = 0;
        List<String> noExitNames = new ArrayList<>(), absentNames = new ArrayList<>();
        Map<String, long[]> byCollege = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Attendance a : attendance.findByEvent(e)) {
            Person p = person(a.getStudent());
            long[] c = byCollege.computeIfAbsent(p.college().isBlank() ? "Other" : p.college().trim(), k -> new long[2]);
            if (!selectedIds.contains(a.getStudent().getId())) walkIns++;
            if (a.completed()) { attended++; c[0]++; }
            else if (a.getStatus() == AttendanceStatus.ABSENT) { absent++; c[1]++; absentNames.add(p.name()); }
            else if (a.getStatus() == AttendanceStatus.PRESENT) { noExit++; noExitNames.add(p.name()); }
        }
        List<Map<String, Object>> colleges = new ArrayList<>();
        byCollege.forEach((k, v) -> { Map<String, Object> m = new LinkedHashMap<>(); m.put("college", k); m.put("attended", v[0]); m.put("absent", v[1]); colleges.add(m); });
        Collections.sort(noExitNames); Collections.sort(absentNames);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("eventId", e.getId()); out.put("title", e.getTitle()); out.put("status", e.getStatus());
        out.put("attended", attended); out.put("absent", absent); out.put("noExit", noExit); out.put("walkIns", walkIns);
        out.put("selected", selected); out.put("confirmed", confirmed); out.put("awaitingConfirm", awaiting); out.put("lateDrops", lateDrops);
        out.put("byCollege", colleges); out.put("noExitNames", noExitNames); out.put("absentNames", absentNames);
        return out;
    }

    /** After completion: tell the zone in-charges and the office the report is ready (in the app, and by email when set up). */
    public void announceReport(Event e) {
        Map<String, Object> s = summary(e);
        String msg = "Report ready for " + e.getTitle() + ": " + s.get("attended") + " attended (entry and exit), " + s.get("absent")
                + " absent, " + s.get("noExit") + " without exit. Download it from Attendance.";
        for (User u : notifier.eventOfficials(e)) {
            notifications.save(new Notification(u.getId(), "EVENT_REPORT", e.getId(), msg));
            if (!mail.isConfigured() || u.getEmail() == null || u.getEmail().endsWith(".invalid") || u.getEmail().endsWith(".local")) continue;
            try { mail.send(u.getEmail(), "Maatram: report ready for " + e.getTitle(), msg); }
            catch (Exception ex) { log.warn("Report email to {} failed: {}", u.getEmail(), ex.getMessage()); }   // never fail completion
        }
    }

    private Map<Long, Attendance> attendanceByStudent(Event e) {
        Map<Long, Attendance> m = new HashMap<>();
        for (Attendance a : attendance.findByEvent(e)) m.put(a.getStudent().getId(), a);
        return m;
    }
    private static Object confirmedCell(EventApplication a) {
        if (a.getStatus() != ApplicationStatus.SELECTED) return "";
        if (a.getConfirmedAt() != null && a.getConfirmBy() != null) return "Yes, " + Ist.when(a.getConfirmedAt());
        return a.isConfirmed() ? "Yes" : "No";
    }
    private static final Comparator<EventApplication> BY_RANK = Comparator
            .comparing((EventApplication a) -> a.getPriorityRank() == null ? Integer.MAX_VALUE : a.getPriorityRank())
            .thenComparing(EventApplication::getAppliedAt);

    /** Selected and waitlisted students in seat order, with confirmation, entry and exit. */
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> rosterXlsx(Event e) {
        Map<Long, Attendance> att = attendanceByStudent(e);
        List<EventApplication> apps = applications.findByEvent(e);
        Excel x = new Excel();
        Excel.Table t = x.table("Roster", e.getTitle() + " - roster (" + Ist.when(e.getStartAt()) + ", " + e.getVenue() + ")",
                "List", "Position", "Name", "College", "Phone", "Email", "Confirmed", "Entry time", "Exit time", "Outcome");
        for (ApplicationStatus st : List.of(ApplicationStatus.SELECTED, ApplicationStatus.WAITLISTED)) {
            int pos = 0;
            for (EventApplication a : apps.stream().filter(a -> a.getStatus() == st).sorted(BY_RANK).toList()) {
                Person p = person(a.getStudent()); Attendance r = att.get(a.getStudent().getId());
                t.row(st == ApplicationStatus.SELECTED ? "Seat" : "Waitlist", ++pos, p.name(), p.college(), p.phone(), p.email(), confirmedCell(a),
                        new Excel.Time(r == null ? null : r.getCheckInAt()), new Excel.Time(r == null ? null : r.getCheckOutAt()), outcome(r));
            }
        }
        return x.download("maatram-roster-" + e.getId() + "-" + Excel.slug(e.getTitle()) + ".xlsx");
    }

    /** Three sheets: Summary, Attendance (every row) and By college. */
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> reportXlsx(Event e) {
        Map<String, Object> s = summary(e);
        Excel x = new Excel();
        Excel.Pairs p = x.pairs("Summary", e.getTitle() + " - event report");
        p.add("Event", e.getTitle()).add("Venue", e.getVenue()).add("Zone", e.getZone() == null || e.getZone().isBlank() ? "All zones" : e.getZone())
                .add("Starts", e.getStartAt()).add("Ends", e.getEndAt()).add("Status", e.getStatus().name())
                .add("Seats", e.getCapacity()).add("Waitlist buffer", e.getBuffer()).gap()
                .add("Selected", s.get("selected")).add("Confirmed", s.get("confirmed")).add("Late drops", s.get("lateDrops"))
                .add("Attended (entry and exit)", s.get("attended")).add("Absent", s.get("absent")).add("Without exit", s.get("noExit"))
                .add("Walk-ins", s.get("walkIns"));

        Map<Long, Attendance> att = attendanceByStudent(e);
        Map<Long, EventApplication> appOf = new HashMap<>();
        for (EventApplication a : applications.findByEvent(e)) appOf.put(a.getStudent().getId(), a);
        Excel.Table t = x.table("Attendance", e.getTitle() + " - attendance",
                "Name", "College", "Phone", "Email", "Seat", "Confirmed", "Status", "Method", "Entry", "Exit", "Counted", "Reason");
        Set<Long> seen = new HashSet<>();
        List<EventApplication> seats = appOf.values().stream().filter(a -> a.getStatus() == ApplicationStatus.SELECTED).sorted(BY_RANK).toList();
        for (EventApplication a : seats) {
            seen.add(a.getStudent().getId());
            Attendance r = att.get(a.getStudent().getId()); Person pp = person(a.getStudent());
            t.row(pp.name(), pp.college(), pp.phone(), pp.email(), "Selected", confirmedCell(a), r == null ? "Not marked" : outcome(r),
                    r == null ? "" : r.getMethod().name(), r == null ? null : r.getCheckInAt(), r == null ? null : r.getCheckOutAt(),
                    r != null && r.completed(), r == null ? "" : r.getEditReason());
        }
        for (Attendance r : att.values()) {
            if (seen.contains(r.getStudent().getId())) continue;
            Person pp = person(r.getStudent());
            t.row(pp.name(), pp.college(), pp.phone(), pp.email(), "Walk-in", "", outcome(r), r.getMethod().name(),
                    r.getCheckInAt(), r.getCheckOutAt(), r.completed(), r.getEditReason());
        }

        Excel.Table d = x.table("Volunteering details", e.getTitle() + " - what each student did",
                "Name", "College", "Status", "Details filled", "What they did", "Count", "Photos link", "Filled at");
        for (EventApplication a : seats) {
            Attendance r = att.get(a.getStudent().getId()); Person pp = person(a.getStudent());
            boolean filled = a.getReportAt() != null;
            d.row(pp.name(), pp.college(), r == null ? "Not marked" : outcome(r), filled ? "Filled" : "Not filled",
                    filled ? a.getReportText() : "", a.getReportCount(), a.getReportLink() == null ? "" : a.getReportLink(), a.getReportAt());
        }

        Excel.Table c = x.table("By college", e.getTitle() + " - by college", "College", "Attended", "Absent");
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) s.get("byCollege");
        for (Map<String, Object> r : rows) c.row(r.get("college"), r.get("attended"), r.get("absent"));
        return x.download("maatram-report-" + e.getId() + "-" + Excel.slug(e.getTitle()) + ".xlsx");
    }
}
