package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/**
 * What the students did together: hours, students, colleges, seeds and trees, homes, calls. Only what was checked counts:
 * attendance at finished volunteering, and contributions an anchor or zone in-charge accepted. Real people and the
 * sample students of the app are counted apart, always.
 */
@Service
public class ImpactService {
    private final EventRepository events; private final AttendanceRepository attendance; private final EventApplicationRepository applications;
    private final ContributionRepository contributions; private final StudentProfileRepository profiles;
    private volatile Map<String, Object> last; private volatile long at;

    public ImpactService(EventRepository events, AttendanceRepository attendance, EventApplicationRepository applications, ContributionRepository contributions, StudentProfileRepository profiles) {
        this.events = events; this.attendance = attendance; this.applications = applications; this.contributions = contributions; this.profiles = profiles;
    }

    private static final class Sum {
        double hours; final Set<Long> students = new HashSet<>(); final Set<String> colleges = new HashSet<>(); long seeds, homes, calls, schools, accepted; final Set<Long> done = new HashSet<>();
        final Map<Long, double[]> perEvent = new LinkedHashMap<>();
        Map<String, Object> view(Map<Long, Event> byId) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("hours", Math.round(hours)); m.put("students", students.size()); m.put("colleges", colleges.size()); m.put("seeds", seeds); m.put("homes", homes); m.put("calls", calls); m.put("schools", schools);
            m.put("volunteering", done.size()); m.put("contributions", accepted);
            m.put("latest", perEvent.entrySet().stream().map(x -> { Event e = byId.get(x.getKey());
                Map<String, Object> r = new LinkedHashMap<>(); r.put("title", e.homeVisit() ? "Home visits" : e.getTitle()); r.put("startAt", e.getStartAt()); r.put("came", (long) x.getValue()[0]); r.put("hours", Math.round(x.getValue()[1])); return r; })
                    .sorted(Comparator.comparing((Map<String, Object> r) -> (java.time.Instant) r.get("startAt")).reversed()).limit(6).toList());
            return m;
        }
    }

    /** Counted again at most once a minute: the page is open to everybody. */
    @Transactional(readOnly = true)
    public Map<String, Object> look() {
        if (last != null && System.currentTimeMillis() - at < 60_000) return last;
        Map<Long, StudentProfile> who = new HashMap<>();
        for (StudentProfile p : profiles.findAll()) who.put(p.getUser().getId(), p);
        Map<Long, Event> byId = new HashMap<>();
        for (Event e : events.real()) byId.put(e.getId(), e);
        Sum real = new Sum(), sample = new Sum();
        Map<String, Integer> written = new HashMap<>();                                       // what the students wrote: how many seeds, homes, calls
        for (EventApplication a : applications.findByReportCountIsNotNull()) written.put(a.getEvent().getId() + "/" + a.getStudent().getId(), a.getReportCount());
        for (Attendance a : attendance.findByStatus(AttendanceStatus.PRESENT)) {
            Event e = byId.get(a.getEvent().getId());
            if (e == null || e.getStatus() != EventStatus.COMPLETED) continue;
            Sum s = sumOf(a.getStudent(), real, sample); double h = CertificateService.hours(e);
            s.hours += h; s.done.add(e.getId()); person(s, a.getStudent(), who);
            double[] x = s.perEvent.computeIfAbsent(e.getId(), k -> new double[2]); x[0]++; x[1] += h;
            Integer n = written.get(e.getId() + "/" + a.getStudent().getId());
            work(s, EventKinds.of(e), n == null ? 0 : n);
        }
        for (Contribution c : contributions.findByStatus(ContributionStatus.VERIFIED)) {
            if (c.getSource() == ContributionSource.APP_ATTENDANCE) continue;                  // counted above
            Sum s = sumOf(c.getStudent(), real, sample);
            s.accepted++; person(s, c.getStudent(), who);
            work(s, c.getCategory(), c.getCount() == null ? (c.getCategory() == ContributionCategory.SCHOOL_VISIT ? 1 : 0) : c.getCount());
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("real", real.view(byId)); out.put("sample", sample.view(byId)); out.put("countedAt", java.time.Instant.now());
        last = out; at = System.currentTimeMillis();
        return out;
    }
    void forget() { last = null; }
    private static Sum sumOf(User u, Sum real, Sum sample) { return Who.sample(u) ? sample : real; }
    private static void person(Sum s, User u, Map<Long, StudentProfile> who) {
        s.students.add(u.getId()); StudentProfile p = who.get(u.getId());
        if (p != null && p.getCollege() != null) s.colleges.add(Names.key(p.getCollege()));
    }
    private static void work(Sum s, ContributionCategory c, int n) {
        switch (c == null ? ContributionCategory.OTHER : c) {
            case PALM_SEED -> s.seeds += n; case PHYSICAL_VERIFICATION -> s.homes += n; case TELE_VERIFICATION -> s.calls += n; case SCHOOL_VISIT -> s.schools += n; default -> { }
        }
    }
}
