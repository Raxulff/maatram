package org.maatram.service;

import org.maatram.allocation.Allocator;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.repository.EventApplicationRepository.SeatHistory;
import org.maatram.repository.EventRepository.Day;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

/**
 * Credits and turns. Credits are waiting time: every yes that got no seat brings 10 of them, and a seat uses them all, so
 * they start again at 0. They are never below 0, and nobody needs any to say yes. Whoever had a seat lets the
 * others go first at the next volunteering; whoever had one and did not come, at the next two. When there was a seat for
 * everybody, it costs nothing. Home visits are apart: they neither use credits nor bring any.
 */
@Service
public class CreditService {
    public static final Set<EventStatus> SEATS_GIVEN = EnumSet.of(EventStatus.ALLOCATED, EventStatus.ONGOING, EventStatus.COMPLETED);

    /** Why somebody stands behind the others this time: the volunteering they have a seat at, and whether they stayed away from it. */
    public record Rest(String title, boolean missed) {}
    /** Where one student stands: how often they said yes, had a seat, did not come; and whether the others go first now. */
    public record Account(int credits, int asked, int seats, int missed, int points, Rest rest) {}

    private final EventApplicationRepository applications; private final AttendanceRepository attendance; private final EventRepository events;
    private final StudentProfileRepository profiles; private final ContributionRepository contributions; private final CollegeIndex collegeIndex;

    public CreditService(EventApplicationRepository applications, AttendanceRepository attendance, EventRepository events, StudentProfileRepository profiles, ContributionRepository contributions, CollegeIndex collegeIndex) {
        this.applications = applications; this.attendance = attendance; this.events = events; this.profiles = profiles; this.contributions = contributions; this.collegeIndex = collegeIndex;
    }

    // ---------------- many students at once ----------------

    /** These students as this volunteering sees them, its own answers left out. */
    public Map<Long, Account> at(Event e, Map<Long, StudentProfile> who, Map<Long, Integer> points) { return accounts(e, e.getPracticeFrom(), who, points); }
    /** These students as they stand now; practiceFrom is given for the ones of a practice run. */
    public Map<Long, Account> now(Instant practiceFrom, Map<Long, StudentProfile> who, Map<Long, Integer> points) { return accounts(null, practiceFrom, who, points); }

    private Map<Long, Account> accounts(Event e, Instant run, Map<Long, StudentProfile> who, Map<Long, Integer> points) {
        Map<Long, List<SeatHistory>> lines = new HashMap<>(); Map<Long, Set<Long>> away = new HashMap<>(); Map<Long, Account> out = new HashMap<>(); Map<String, Near> near = new HashMap<>();
        for (SeatHistory h : run == null ? applications.seatHistory(SEATS_GIVEN) : applications.seatHistory(SEATS_GIVEN, run))
            if (who.containsKey(h.studentId()) && (e == null || !h.eventId().equals(e.getId()))) lines.computeIfAbsent(h.studentId(), k -> new ArrayList<>()).add(h);
        for (var m : attendance.missed()) if (who.containsKey(m.studentId())) away.computeIfAbsent(m.studentId(), k -> new HashSet<>()).add(m.eventId());
        List<Day> days = run == null ? events.calendar() : events.calendar(run);
        who.forEach((id, p) -> {
            String zone = run == null && p != null ? collegeIndex.zoneOf(p.getCollege()) : null;                          // a practice run is one line for everybody in it
            out.put(id, account(lines.getOrDefault(id, List.of()), away.getOrDefault(id, Set.of()), near.computeIfAbsent(String.valueOf(zone), k -> near(days, e, zone)), points.getOrDefault(id, 0)));
        });
        return out;
    }

    // ---------------- the rule ----------------

    /** What stands right before and right after a volunteering for the students of one zone. */
    private record Near(Day before, Day earlier, Day after) {}
    /** Without a volunteering: the two whose seats were given last in the calendar. */
    private static Near near(List<Day> days, Event e, String zone) {
        boolean home = e != null && e.homeVisit(); Instant now = Instant.now();
        Day before = null, earlier = null, after = null;
        for (Day d : days) {
            if (Boolean.TRUE.equals(d.home()) != home || !EventZones.forZone(d.zone(), zone) || (!d.seatsGiven() && d.endAt().isBefore(now)) || (e != null && d.id().equals(e.getId()))) continue;      // never took place
            boolean first = e == null ? d.seatsGiven() : d.startAt().isBefore(e.getStartAt()) || (d.startAt().equals(e.getStartAt()) && d.id() < e.getId());
            if (first) { earlier = before; before = d; } else if (e != null && after == null) after = d;
        }
        return new Near(before, earlier, after);
    }

    private static boolean seat(SeatHistory h) { return h.status() == ApplicationStatus.SELECTED || Boolean.TRUE.equals(h.lateDrop()); }
    /** Said yes, stood in the line and got no seat. Somebody who gave the seat back in time is left out: it counts for nothing. */
    private static boolean waited(SeatHistory h) { return !seat(h) && h.rank() != null && (h.status() == ApplicationStatus.WAITLISTED || h.status() == ApplicationStatus.NOT_SELECTED); }
    /** One line of the account. what: WAITED, SEAT, FREE (a seat that cost nothing), MISSED. */
    private record Step(SeatHistory line, String what, int change, int credits) {}

    /** The account from its first line to its last. */
    private static List<Step> walk(Collection<SeatHistory> mine, Set<Long> away) {
        List<Step> out = new ArrayList<>(); int credits = 0;
        List<SeatHistory> order = new ArrayList<>(mine); order.sort(Comparator.comparing(SeatHistory::at).thenComparing(SeatHistory::eventId));
        for (SeatHistory h : order) {
            if (Boolean.TRUE.equals(h.home()) || !(seat(h) || waited(h))) continue;
            int worth = h.credit() == null ? Allocator.WAIT : h.credit(), was = credits;                      // from before it was written down
            boolean missed = seat(h) && away.contains(h.eventId());
            credits = !seat(h) ? credits + worth : worth > 0 || missed ? 0 : credits;
            out.add(new Step(h, missed ? "MISSED" : !seat(h) ? "WAITED" : worth > 0 ? "SEAT" : "FREE", credits - was, credits));
        }
        return out;
    }

    private static Account account(Collection<SeatHistory> mine, Set<Long> away, Near n, int points) {
        List<Step> steps = walk(mine, away); Set<Long> had = new HashSet<>();
        for (SeatHistory h : mine) if (seat(h)) had.add(h.eventId());
        Rest rest = null; Day b = n.before(), b2 = n.earlier(), a = n.after();
        if (b != null && had.contains(b.id())) rest = new Rest(b.title(), away.contains(b.id()));
        else if (b2 != null && had.contains(b2.id()) && away.contains(b2.id())) rest = new Rest(b2.title(), true);
        else if (a != null && had.contains(a.id())) rest = new Rest(a.title(), false);
        return new Account(steps.isEmpty() ? 0 : steps.get(steps.size() - 1).credits(), steps.size(), (int) steps.stream().filter(s -> seat(s.line())).count(),
                (int) steps.stream().filter(s -> s.what().equals("MISSED")).count(), points, rest);
    }

    // ---------------- one student ----------------

    /** What one student did so far, read once for all the volunteering on their page. */
    public final class Own {
        private final List<EventApplication> apps; private final Set<Long> away = new HashSet<>(); private final String zone; public final int points;
        private final Map<Instant, List<Day>> days = new HashMap<>(); private List<Day> real;
        private Own(User student, List<EventApplication> apps, String zone, int points) {
            this.apps = apps; this.zone = zone; this.points = points;
            for (Attendance a : attendance.findByStudent(student)) if (a.getStatus() == AttendanceStatus.ABSENT) away.add(a.getEvent().getId());
        }
        private List<SeatHistory> lines(Instant run, Long except) {
            return apps.stream().filter(a -> SEATS_GIVEN.contains(a.getEvent().getStatus()) && Objects.equals(run, a.getEvent().getPracticeFrom()) && !a.getEvent().getId().equals(except)).map(CreditService::line).toList();
        }
        private List<Day> days(Instant run) { if (run != null) return days.computeIfAbsent(run, events::calendar); if (real == null) real = events.calendar(); return real; }
        public Account at(Event e) { return account(lines(e.getPracticeFrom(), e.getId()), away, near(days(e.getPracticeFrom()), e, e.practice() ? null : zone), points); }
        public Account now() { return account(lines(null, null), away, near(days(null), null, zone), points); }
    }
    private static SeatHistory line(EventApplication a) {
        Event e = a.getEvent();
        return new SeatHistory(e.getId(), a.getStudent().getId(), a.getStatus(), a.isLateDrop(), a.getPriorityRank(), a.getCredit(), e.getPrivateVisit(), e.getSeatsAt() != null ? e.getSeatsAt() : e.getApplyDeadline());
    }
    public Own own(User student, List<EventApplication> apps) {
        return new Own(student, apps, profiles.findByUser(student).map(p -> collegeIndex.zoneOf(p.getCollege())).orElse(null), VolunteerPoints.total(contributions.findByStudent(student)));
    }

    /** The account the student sees: how many credits, what the next yes brings, whether the others go first now, and every line of it, the newest first. */
    @Transactional(readOnly = true)
    public Map<String, Object> book(User student) {
        List<EventApplication> apps = applications.findByStudent(student); Own own = own(student, apps); Account a = own.now();
        Map<Long, Event> of = new HashMap<>(); for (EventApplication x : apps) of.put(x.getEvent().getId(), x.getEvent());
        Map<String, Object> m = new LinkedHashMap<>(); put(m, a);
        if (a.rest() != null) {                                                                                         // where the others go first: the next one, if it is known already
            Near n = near(own.days(null), null, own.zone);
            m.put("restAt", own.days(null).stream().filter(d -> !d.seatsGiven() && !Boolean.TRUE.equals(d.home()) && EventZones.forZone(d.zone(), own.zone) && d.startAt().isAfter(n.before().startAt()) && d.endAt().isAfter(Instant.now())).map(Day::title).findFirst().orElse(null));
        }
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Step s : walk(own.lines(null, null), own.away)) {
            Event e = of.get(s.line().eventId()); Map<String, Object> x = new LinkedHashMap<>();
            x.put("eventId", e.getId()); x.put("title", e.getTitle()); x.put("startAt", e.getStartAt()); x.put("at", s.line().at()); x.put("what", s.what()); x.put("change", s.change()); x.put("credits", s.credits());
            lines.add(x);
        }
        Collections.reverse(lines); m.put("lines", lines);
        return m;
    }

    /** The numbers for a page. */
    public static void put(Map<String, Object> m, Account a) {
        if (a == null) return;
        m.put("credits", a.credits()); m.put("asked", a.asked()); m.put("seatsHad", a.seats()); m.put("noShows", a.missed()); m.put("points", a.points()); m.put("gain", Allocator.WAIT);
        m.put("rest", a.rest() == null ? null : a.rest().title()); m.put("restMissed", a.rest() != null && a.rest().missed());
    }

    // ---------------- writing it down ----------------

    /** What waiting is worth at this volunteering: nothing when everybody got a seat, and at a home visit. */
    static int worth(Event e, boolean seatsForAll) { return seatsForAll || e.homeVisit() ? 0 : Allocator.WAIT; }
    /** Does this answer count in the account at all? */
    static boolean counts(EventApplication a) { SeatHistory h = line(a); return seat(h) || waited(h); }

    /** Volunteering from before credits were kept like this: written down once, as it stands today. Its seats were given before now, whatever its closing time says. */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Transactional
    public int bookOld() {
        Instant now = Instant.now();
        for (Event e : events.findAll()) if (e.getSeatsAt() == null && SEATS_GIVEN.contains(e.getStatus())) { e.setSeatsAt(e.getApplyDeadline().isBefore(now) ? e.getApplyDeadline() : now); events.save(e); }
        Map<Long, Event> open = new LinkedHashMap<>();
        for (EventApplication a : applications.findByCreditIsNullAndEvent_StatusIn(SEATS_GIVEN)) if (counts(a)) open.put(a.getEvent().getId(), a.getEvent());
        for (Event e : open.values()) {
            List<EventApplication> all = applications.findByEvent(e);
            int worth = worth(e, all.stream().noneMatch(a -> waited(line(a))));
            for (EventApplication a : all) if (a.getCredit() == null && counts(a)) { a.setCredit(worth); applications.save(a); }
        }
        return open.size();
    }
}
