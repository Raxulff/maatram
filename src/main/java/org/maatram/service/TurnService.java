package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.repository.AttendanceRepository.Mark;
import org.maatram.repository.EventApplicationRepository.Seat;
import org.maatram.repository.EventRepository.Day;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

/**
 * Whose turn it is. Every student has a count: how often they were at a volunteering. It goes up by 1 every time they come,
 * with or without a seat, and a home visit counts like any other. A seat they have at one that is still to come counts
 * already, or the same student could get two seats before somebody else has one. The lowest count goes first (see Allocator).
 * Whoever had a seat and did not come keeps the count and stands behind the others who have the same, until they come again.
 * Whoever was there last time lets the others go first: with "Equal chance" those with the same count, at a home visit and
 * with "More points first" everybody.
 */
@Service
public class TurnService {
    public static final Set<EventStatus> SEATS_GIVEN = EnumSet.of(EventStatus.ALLOCATED, EventStatus.ONGOING, EventStatus.COMPLETED);

    /** The volunteering somebody had a seat at last time, and whether they stayed away from it; ahead: they have one at the next one after this. */
    public record Rest(String title, boolean missed, boolean ahead) {}
    /**
     * Where one student stands. went: how often they were there. soon: seats at volunteering still to come, next: the first of
     * them. missed: seats they did not come to since they were there the last time, missedAt: the latest of them; noShows: all of them.
     */
    public record Account(int went, int soon, String next, int missed, String missedAt, int noShows, int points, Rest rest) {
        /** What the order goes by. */
        public int count() { return went + soon; }
    }

    private final EventApplicationRepository applications; private final AttendanceRepository attendance; private final EventRepository events;
    private final StudentProfileRepository profiles; private final ContributionRepository contributions; private final CollegeIndex collegeIndex;

    public TurnService(EventApplicationRepository applications, AttendanceRepository attendance, EventRepository events, StudentProfileRepository profiles, ContributionRepository contributions, CollegeIndex collegeIndex) {
        this.applications = applications; this.attendance = attendance; this.events = events; this.profiles = profiles; this.contributions = contributions; this.collegeIndex = collegeIndex;
    }

    // ---------------- many students at once ----------------

    /** These students as this volunteering sees them, their own mark or seat at it left out. */
    public Map<Long, Account> at(Event e, Map<Long, StudentProfile> who, Map<Long, Integer> points) { return accounts(e, e.getPracticeFrom(), who, points); }
    /** These students as they stand now; practiceFrom is given for the ones of a practice run. */
    public Map<Long, Account> now(Instant practiceFrom, Map<Long, StudentProfile> who, Map<Long, Integer> points) { return accounts(null, practiceFrom, who, points); }

    private Map<Long, Account> accounts(Event e, Instant run, Map<Long, StudentProfile> who, Map<Long, Integer> points) {
        Map<Long, List<Mark>> marks = new HashMap<>(); Map<Long, List<Seat>> seats = new HashMap<>(); Map<Long, Account> out = new HashMap<>(); Map<String, Near> near = new HashMap<>();
        for (Mark m : run == null ? attendance.marks() : attendance.marks(run)) if (who.containsKey(m.studentId()) && !here(e, m.eventId())) marks.computeIfAbsent(m.studentId(), k -> new ArrayList<>()).add(m);
        for (Seat s : run == null ? applications.seats(SEATS_GIVEN) : applications.seats(SEATS_GIVEN, run)) if (who.containsKey(s.studentId()) && !here(e, s.eventId())) seats.computeIfAbsent(s.studentId(), k -> new ArrayList<>()).add(s);
        List<Day> days = e == null ? List.of() : run == null ? events.calendar() : events.calendar(run);
        who.forEach((id, p) -> {
            List<Mark> m = marks.getOrDefault(id, List.of()); List<Seat> s = seats.getOrDefault(id, List.of());
            String zone = run == null && p != null ? collegeIndex.zoneOf(p.getCollege()) : null;                          // a practice run is one line for everybody in it
            out.put(id, account(m, s, points.getOrDefault(id, 0), e == null ? null : rest(m, s, near.computeIfAbsent(String.valueOf(zone), k -> near(days, e, zone)))));
        });
        return out;
    }
    private static boolean here(Event e, Long id) { return e != null && id.equals(e.getId()); }

    /** The count of everybody who was ever there or has a seat, this volunteering left out: a free seat is offered to the lowest first. */
    public Map<Long, Integer> counts(Event except) {
        Map<Long, Integer> n = new HashMap<>(); Set<List<Long>> marked = new HashSet<>();
        for (Mark m : attendance.marks()) if (!here(except, m.eventId())) { marked.add(List.of(m.studentId(), m.eventId())); if (m.status() == AttendanceStatus.PRESENT) n.merge(m.studentId(), 1, Integer::sum); }
        for (Seat s : applications.seats(SEATS_GIVEN)) if (!here(except, s.eventId()) && toCome(s) && !marked.contains(List.of(s.studentId(), s.eventId()))) n.merge(s.studentId(), 1, Integer::sum);
        return n;
    }

    // ---------------- the rule ----------------

    /** A seat somebody still has at a volunteering that is not over. */
    private static boolean toCome(Seat s) { return s.status() == ApplicationStatus.SELECTED && s.event() != EventStatus.COMPLETED; }
    private static String name(String title, Boolean home) { return Boolean.TRUE.equals(home) ? "Home visit" : title; }

    private static Account account(Collection<Mark> mine, Collection<Seat> seats, int points, Rest rest) {
        List<Mark> marks = new ArrayList<>(mine); marks.sort(Comparator.comparing(Mark::startAt).thenComparing(Mark::eventId));
        int went = 0, missed = 0, noShows = 0; String missedAt = null; Set<Long> marked = new HashSet<>();
        for (Mark m : marks) {
            marked.add(m.eventId());
            if (m.status() == AttendanceStatus.PRESENT) { went++; missed = 0; missedAt = null; } else { missed++; noShows++; missedAt = name(m.title(), m.home()); }          // coming again makes it good
        }
        List<Seat> soon = seats.stream().filter(s -> toCome(s) && !marked.contains(s.eventId())).sorted(Comparator.comparing(Seat::startAt).thenComparing(Seat::eventId)).toList();
        return new Account(went, soon.size(), soon.isEmpty() ? null : name(soon.get(0).title(), soon.get(0).home()), missed, missedAt, noShows, points, rest);
    }

    /** What stands right before and right after a volunteering for the students of one zone; home visits apart from the others. */
    private record Near(Day before, Day earlier, Day after) {}
    private static Near near(List<Day> days, Event e, String zone) {
        Instant now = Instant.now(); Day before = null, earlier = null, after = null;
        for (Day d : days) {
            if (Boolean.TRUE.equals(d.home()) != e.homeVisit() || !EventZones.forZone(d.zone(), zone) || (!d.seatsGiven() && d.endAt().isBefore(now)) || here(e, d.id())) continue;      // never took place
            if (d.startAt().isBefore(e.getStartAt()) || (d.startAt().equals(e.getStartAt()) && d.id() < e.getId())) { earlier = before; before = d; } else if (after == null) after = d;
        }
        return new Near(before, earlier, after);
    }
    /** Whoever had a seat lets the others go first at the next volunteering; whoever had one and did not come, at the next two. */
    private static Rest rest(Collection<Mark> marks, Collection<Seat> seats, Near n) {
        Set<Long> had = new HashSet<>(), away = new HashSet<>(); Day b = n.before(), b2 = n.earlier(), a = n.after();
        for (Seat s : seats) had.add(s.eventId());
        for (Mark m : marks) { had.add(m.eventId()); if (m.status() == AttendanceStatus.ABSENT) away.add(m.eventId()); }
        return b != null && had.contains(b.id()) ? new Rest(b.title(), away.contains(b.id()), false) : b2 != null && away.contains(b2.id()) ? new Rest(b2.title(), true, false)
                : a != null && had.contains(a.id()) ? new Rest(a.title(), false, true) : null;
    }

    // ---------------- one student ----------------

    /** What one student did so far, read once for all the volunteering on their page. */
    public final class Own {
        private final Map<Instant, List<Mark>> marks = new HashMap<>(); private final Map<Instant, List<Seat>> seats = new HashMap<>(); private final Map<Instant, List<Day>> days = new HashMap<>();        // null stands for what is real, a time for one practice run
        private final String zone; public final int points;
        private Own(User student, List<EventApplication> apps, String zone, int points) {
            this.zone = zone; this.points = points;
            for (Attendance a : attendance.findByStudent(student)) if (a.getStatus() == AttendanceStatus.PRESENT || a.getStatus() == AttendanceStatus.ABSENT) { Event e = a.getEvent();
                marks.computeIfAbsent(e.getPracticeFrom(), k -> new ArrayList<>()).add(new Mark(student.getId(), e.getId(), e.getTitle(), e.getStartAt(), a.getStatus(), e.getPrivateVisit())); }
            for (EventApplication a : apps) { Event e = a.getEvent();
                if (SEATS_GIVEN.contains(e.getStatus()) && (a.getStatus() == ApplicationStatus.SELECTED || a.isLateDrop())) seats.computeIfAbsent(e.getPracticeFrom(), k -> new ArrayList<>()).add(new Seat(student.getId(), e.getId(), e.getTitle(), e.getStartAt(), e.getStatus(), a.getStatus(), e.getPrivateVisit())); }
        }
        private List<Day> days(Instant run) { return days.computeIfAbsent(run, k -> k == null ? events.calendar() : events.calendar(k)); }
        /** rest is only said where it goes before everything else: at a home visit, and with "More points first". */
        public Account at(Event e) {
            Instant run = e.getPracticeFrom();
            List<Mark> m = marks.getOrDefault(run, List.of()).stream().filter(x -> !here(e, x.eventId())).toList(); List<Seat> s = seats.getOrDefault(run, List.of()).stream().filter(x -> !here(e, x.eventId())).toList();
            return account(m, s, points, e.homeVisit() || e.morePointsFirst() ? rest(m, s, near(days(run), e, run == null ? zone : null)) : null);
        }
        public Account now() { return account(marks.getOrDefault(null, List.of()), seats.getOrDefault(null, List.of()), points, null); }
    }
    public Own own(User student, List<EventApplication> apps) {
        return new Own(student, apps, profiles.findByUser(student).map(p -> collegeIndex.zoneOf(p.getCollege())).orElse(null), VolunteerPoints.total(contributions.findByStudent(student)));
    }

    /** The student's own page: the count and what it means now, the points and where they come from, and every volunteering that counts, the newest first. */
    @Transactional(readOnly = true)
    public Map<String, Object> book(User student) {
        List<EventApplication> apps = applications.findByStudent(student); List<Attendance> marks = attendance.findByStudent(student); Set<Long> marked = new HashSet<>();
        Map<String, Object> m = new LinkedHashMap<>(); put(m, own(student, apps).now());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Attendance a : marks) if (!a.getEvent().practice() && (a.getStatus() == AttendanceStatus.PRESENT || a.getStatus() == AttendanceStatus.ABSENT)) { marked.add(a.getEvent().getId()); lines.add(line(a.getEvent(), a.completed() ? "CAME" : "MISSED")); }
        for (EventApplication a : apps) if (!a.getEvent().practice() && a.getStatus() == ApplicationStatus.SELECTED && SEATS_GIVEN.contains(a.getEvent().getStatus()) && a.getEvent().getStatus() != EventStatus.COMPLETED && !marked.contains(a.getEvent().getId())) lines.add(line(a.getEvent(), "SOON"));
        lines.sort(Comparator.comparing((Map<String, Object> x) -> (Instant) x.get("startAt")).reversed()); m.put("lines", lines);
        int here = 0; for (Contribution c : contributions.findByStudent(student)) if (c.getSource() == ContributionSource.APP_ATTENDANCE) here += VolunteerPoints.of(c);
        m.put("pointsHere", here); m.put("coming", VolunteerPoints.COMING);
        Map<String, Integer> worth = new LinkedHashMap<>();
        for (ContributionCategory c : List.of(ContributionCategory.TELE_VERIFICATION, ContributionCategory.PALM_SEED, ContributionCategory.SCHOOL_VISIT, ContributionCategory.PHYSICAL_VERIFICATION, ContributionCategory.OTHER)) worth.put(c.name(), VolunteerPoints.forComing(c));
        m.put("worth", worth);
        return m;
    }
    /** what: CAME, SOON (a seat at one that is still to come) or MISSED. points: what it brought, or will bring. */
    private static Map<String, Object> line(Event e, String what) {
        Map<String, Object> x = new LinkedHashMap<>();
        x.put("eventId", e.getId()); x.put("title", name(e.getTitle(), e.getPrivateVisit())); x.put("startAt", e.getStartAt()); x.put("what", what); x.put("points", what.equals("MISSED") ? 0 : worth(e));
        return x;
    }
    /** The points for coming to this volunteering. */
    public static int worth(Event e) { return VolunteerPoints.forComing(EventKinds.of(e)); }

    /** The numbers for a page. */
    public static void put(Map<String, Object> m, Account a) {
        if (a == null) return;
        m.put("count", a.count()); m.put("went", a.went()); m.put("next", a.next()); m.put("missed", a.missed()); m.put("missedAt", a.missedAt()); m.put("noShows", a.noShows()); m.put("points", a.points());
        m.put("rest", a.rest() == null ? null : a.rest().title()); m.put("restMissed", a.rest() != null && a.rest().missed());
    }
}
