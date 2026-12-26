package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.service.AllocationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Palm seed plantations that need 5 people, run through the real seat-giving with the real database. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:plantation;DB_CLOSE_DELAY=-1")
class PlantationTurnsTest {
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired AllocationService allocation;
    @Autowired org.maatram.service.TurnService turns;

    private User mod() { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.MODERATOR); return users.save(u); }
    private int number = 0;
    private User student(int points) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName("S" + (char) ('a' + number++)); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setYear(2); p.setStatus(ProfileStatus.VERIFIED);
        profiles.save(p);
        give(u, points);
        return u;
    }
    /** Accepted outside volunteering worth this many points: palm seeds 10, other 15, a phone call 3. */
    private void give(User u, int points) {
        while (points > 0) {
            ContributionCategory c = points >= 25 || points == 15 ? ContributionCategory.OTHER : points >= 10 ? ContributionCategory.PALM_SEED : ContributionCategory.TELE_VERIFICATION;
            Contribution x = new Contribution(); x.setStudent(u); x.setTitle("t"); x.setDate(LocalDate.now()); x.setKind(ContributionKind.OUTSIDE); x.setCategory(c); x.setStatus(ContributionStatus.VERIFIED);
            contributions.save(x);
            points -= c == ContributionCategory.OTHER ? 15 : c == ContributionCategory.PALM_SEED ? 10 : 3;
        }
    }
    private List<User> students(int... points) { List<User> l = new ArrayList<>(); for (int p : points) l.add(student(p)); return l; }

    private int week = 0;
    /** One plantation: these students say yes, seats are given. Each is a week after the one before, so nobody would have to be at two places. */
    private Event plantation(User mod, int places, int waiting, List<User> yes) {
        Event e = new Event();
        e.setTitle("Palm seed plantation"); e.setVenue("Lake"); e.setCapacity(places); e.setBuffer(waiting); e.setCreatedBy(mod.getId());
        e.setStartAt(Instant.now().plus(10 + 7L * week++, ChronoUnit.DAYS)); e.setEndAt(e.getStartAt().plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS));
        e.setStatus(EventStatus.PUBLISHED); e = events.save(e);
        for (User u : yes) { EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(u); a.setResponse(ApplicationResponse.ACCEPTED); a.setEagerness(Eagerness.MEDIUM); apps.save(a); }
        allocation.run(mod, e.getId());
        return e;
    }
    private Set<Long> going(Event e) { Set<Long> s = new HashSet<>(); for (EventApplication a : apps.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED) s.add(a.getStudent().getId()); return s; }
    /** The day itself: everybody with a seat comes, except these. */
    private void held(Event e, User... away) {
        Set<Long> not = new HashSet<>(); for (User u : away) not.add(u.getId());
        for (EventApplication a : apps.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED) mark(e, a.getStudent(), not.contains(a.getStudent().getId()) ? AttendanceStatus.ABSENT : AttendanceStatus.PRESENT);
        e.setStatus(EventStatus.COMPLETED); events.save(e);
    }
    private void mark(Event e, User u, AttendanceStatus s) { Attendance a = new Attendance(); a.setEvent(e); a.setStudent(u); a.setStatus(s); a.setMethod(AttendanceMethod.MANUAL); attendance.save(a); }
    private org.maatram.service.TurnService.Account of(User u) { return turns.own(u, apps.findByStudent(u)).now(); }
    private List<Integer> counts(List<User> who) { return who.stream().map(u -> of(u).count()).toList(); }
    private Set<Long> ids(List<User> l) { return l.stream().map(User::getId).collect(java.util.stream.Collectors.toSet()); }

    /** Each test has its own calendar: what other tests planned is not the volunteering right before. */
    @org.junit.jupiter.api.BeforeEach void clean() { attendance.deleteAll(); apps.deleteAll(); events.deleteAll(); }

    @Test
    void everybodyGoesOnceBeforeAnybodyGoesTwice() {
        User mod = mod(); List<User> all = students(new int[12]);
        Event one = plantation(mod, 5, 0, all); assertEquals(ids(all.subList(0, 5)), going(one), "all level: A to Z"); held(one);
        assertEquals(List.of(1, 1, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0), counts(all), "it goes up by 1 for everybody who came");
        Event two = plantation(mod, 5, 0, all); assertEquals(ids(all.subList(5, 10)), going(two)); held(two);
        Event three = plantation(mod, 5, 0, all); Set<Long> go = going(three);
        assertTrue(go.containsAll(ids(all.subList(10, 12))), "the last two who have not been there go first");
        assertTrue(Collections.disjoint(go, ids(all.subList(5, 10))), "the other seats go to those who were there before last time, not to those of last time");
    }

    @Test
    void aSeatThatIsStillToComeCountsAlready() {
        User mod = mod(); List<User> all = students(new int[12]);
        Set<Long> one = going(plantation(mod, 5, 0, all)), two = going(plantation(mod, 5, 0, all));                     // nobody was there yet, but nobody gets two seats before the others have one
        assertTrue(Collections.disjoint(one, two)); assertEquals(1, of(all.get(0)).count()); assertEquals(0, of(all.get(0)).went()); assertEquals("Palm seed plantation", of(all.get(0)).next());
        Set<Long> three = going(plantation(mod, 5, 0, all)); assertTrue(three.containsAll(ids(all.subList(10, 12))));
    }

    @Test
    void morePointsNeverBuyASeat() {
        User mod = mod(); List<User> s = students(0, 3, 10, 10, 20, 30, 50, 100);
        Event one = plantation(mod, 5, 0, s); assertEquals(java.util.stream.Stream.of(7, 6, 5, 4, 2).map(i -> s.get(i).getId()).collect(java.util.stream.Collectors.toSet()), going(one), "the same count, college and year: more points, then A to Z"); held(one);
        Set<Long> two = going(plantation(mod, 5, 0, s));
        for (User u : s) if (!going(one).contains(u.getId())) assertTrue(two.contains(u.getId()), "whoever has not been there goes now, even with 0 points");
    }

    @Test
    void whoeverMissedASeatStandsBehindTheOthersWithTheSameCountUntilTheyCome() {
        User mod = mod(); List<User> s = students(0, 0, 0); User a = s.get(0), b = s.get(1), c = s.get(2);
        Event one = plantation(mod, 1, 0, s); assertEquals(Set.of(a.getId()), going(one)); held(one, a);
        assertEquals(0, of(a).count()); assertEquals(1, of(a).missed()); assertEquals("Palm seed plantation", of(a).missedAt());
        Event two = plantation(mod, 1, 0, s); assertEquals(Set.of(b.getId()), going(two), "a stands behind b and c"); held(two);
        Event three = plantation(mod, 1, 0, s); assertEquals(Set.of(c.getId()), going(three)); held(three);
        Event four = plantation(mod, 1, 0, s); assertEquals(Set.of(a.getId()), going(four), "still the lowest count, so before those who were there"); held(four);
        assertEquals(1, of(a).count()); assertEquals(0, of(a).missed(), "came again, so it is forgotten"); assertEquals(1, of(a).noShows());
        Event five = plantation(mod, 1, 0, s); assertEquals(Set.of(b.getId()), going(five), "all have 1 now, and a was there last time");
    }

    @Test
    void givingASeatBackInTimeChangesNothing() {
        User mod = mod(); List<User> s = students(new int[7]); Event e = plantation(mod, 5, 2, s); User back = s.get(0);
        allocation.declineAfterAllocation(back, apps.findByEventAndStudent(e, back).orElseThrow());
        assertEquals(5, going(e).size(), "the first on the waiting list takes the seat"); assertTrue(going(e).contains(s.get(5).getId())); held(e);
        assertEquals(0, of(back).count()); assertEquals(0, of(back).missed());
        assertTrue(going(plantation(mod, 2, 0, s)).contains(back.getId()), "still among the first");
    }

    @Test
    void whoeverComesCountsWithOrWithoutASeat() {
        User mod = mod(); List<User> s = students(0, 0, 0); Event e = plantation(mod, 1, 0, s.subList(0, 2)); mark(e, s.get(2), AttendanceStatus.PRESENT); held(e);
        assertEquals(List.of(1, 0, 1), counts(s)); assertEquals(Set.of(s.get(1).getId()), going(plantation(mod, 1, 0, s)));
        Event room = plantation(mod, 9, 0, s); held(room); assertEquals(List.of(2, 2, 2), counts(s).stream().map(x -> Math.min(x, 2)).toList(), "also when there was a seat for everybody");
        assertEquals(Map.of(s.get(0).getId(), 2, s.get(1).getId(), 2, s.get(2).getId(), 2).keySet(), turns.counts(new Event()).keySet());
    }

    @Test
    void withMorePointsFirstWhoeverWasThereLastTimeStillLetsTheOthersGo() {
        User mod = mod(); List<User> s = students(50, 10);
        Event one = plantation(mod, 1, 0, s); assertEquals(Set.of(s.get(0).getId()), going(one)); held(one);
        Event e = new Event(); e.setTitle("Expert"); e.setVenue("V"); e.setCapacity(1); e.setBuffer(0); e.setCreatedBy(mod.getId()); e.setStatus(EventStatus.PUBLISHED); e.setPriority("MORE_POINTS");
        e.setStartAt(one.getStartAt().plus(1, ChronoUnit.DAYS)); e.setEndAt(e.getStartAt().plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS)); e = events.save(e);
        for (User u : s) { EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(u); a.setResponse(ApplicationResponse.ACCEPTED); apps.save(a); }
        assertEquals("Palm seed plantation", turns.own(s.get(0), apps.findByStudent(s.get(0))).at(e).rest().title());
        allocation.run(mod, e.getId()); assertEquals(Set.of(s.get(1).getId()), going(e));
    }

    @Test
    void theStudentSeesTheCountThePointsAndEveryVolunteeringThatCounts() {
        User mod = mod(); List<User> s = students(13, 0); User u = s.get(0);
        held(plantation(mod, 1, 0, s)); held(plantation(mod, 2, 0, s), u); plantation(mod, 2, 0, s);
        var book = turns.book(u);
        assertEquals(2, book.get("count")); assertEquals(1, book.get("went")); assertEquals(1, book.get("missed")); assertEquals("Palm seed plantation", book.get("next")); assertEquals(5, book.get("coming")); assertEquals(13, book.get("points"));
        assertEquals(Map.of("TELE_VERIFICATION", 8, "PALM_SEED", 15, "SCHOOL_VISIT", 15, "PHYSICAL_VERIFICATION", 15, "OTHER", 20), book.get("worth"));
        @SuppressWarnings("unchecked") var lines = (List<Map<String, Object>>) book.get("lines");
        assertEquals(List.of("SOON", "MISSED", "CAME"), lines.stream().map(l -> l.get("what")).toList()); assertEquals(List.of(15, 0, 15), lines.stream().map(l -> l.get("points")).toList());
        assertEquals(List.of(), turns.book(student(0)).get("lines"));
    }
}
