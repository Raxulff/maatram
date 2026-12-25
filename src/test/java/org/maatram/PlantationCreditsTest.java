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
class PlantationCreditsTest {
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired AllocationService allocation;
    @Autowired org.maatram.service.CreditService accounts;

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
    /** The credits as the student sees them, asked by a new plantation that everybody says yes to. */
    private Map<Long, Integer> credits(User mod, List<User> who) {
        Event e = new Event(); e.setTitle("Next"); e.setVenue("V"); e.setCapacity(5); e.setBuffer(0); e.setCreatedBy(mod.getId()); e.setStatus(EventStatus.PUBLISHED);
        e.setStartAt(Instant.now().plus(20, ChronoUnit.DAYS)); e.setEndAt(e.getStartAt().plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(Instant.now().plus(15, ChronoUnit.DAYS)); e = events.save(e);
        List<EventApplication> yes = new ArrayList<>();
        for (User u : who) { EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(u); a.setResponse(ApplicationResponse.ACCEPTED); yes.add(a); }
        Map<Long, Integer> m = new HashMap<>(); allocation.accountsFor(e, yes).forEach((id, s) -> m.put(id, s.credits())); events.delete(e); return m;
    }

    /** Each test has its own calendar: what other tests planned is not the volunteering right before. */
    @org.junit.jupiter.api.BeforeEach void clean() { attendance.deleteAll(); apps.deleteAll(); events.deleteAll(); }

    @Test
    void everybodyGetsATurnAndCreditsComeBackByWaiting() {
        User mod = mod(); List<User> all = students(new int[12]); Set<Long> been = new HashSet<>();
        Set<Long> one = going(plantation(mod, 5, 0, all)); assertEquals(5, one.size()); been.addAll(one);
        assertEquals(all.subList(0, 5).stream().map(User::getId).collect(java.util.stream.Collectors.toSet()), one, "all level: A to Z");
        var c = credits(mod, all);
        for (User u : all) assertEquals(one.contains(u.getId()) ? 0 : 10, c.get(u.getId()), "a yes without a seat brings 10, a seat never takes anybody below 0");
        Set<Long> two = going(plantation(mod, 5, 0, all)); assertTrue(Collections.disjoint(one, two), "nobody goes twice while others wait"); been.addAll(two);
        List<Long> left = all.stream().map(User::getId).filter(id -> !been.contains(id)).toList(); assertEquals(2, left.size());
        for (Long id : left) assertEquals(20, credits(mod, all).get(id));
        Set<Long> three = going(plantation(mod, 5, 0, all)); assertTrue(three.containsAll(left), "the two who waited longest go first"); assertTrue(Collections.disjoint(two, three), "whoever went last time lets the others go");
        been.addAll(three); assertEquals(12, been.size());
    }

    @Test
    void morePointsGoFirstAmongEqualsAndTheOthersComeNext() {
        User mod = mod(); List<User> s = students(0, 3, 10, 10, 20, 30, 50, 100);
        Set<Long> one = going(plantation(mod, 5, 0, s));
        assertEquals(java.util.stream.Stream.of(7, 6, 5, 4, 2).map(i -> s.get(i).getId()).collect(java.util.stream.Collectors.toSet()), one, "nobody waited yet, so points decide, then A to Z");
        Set<Long> two = going(plantation(mod, 5, 0, s));
        for (User u : s) if (!one.contains(u.getId())) assertTrue(two.contains(u.getId()), "whoever missed the first one goes to the second, even with 0 points");
        // 100 points bring nobody back sooner: the three who wait go before
        assertEquals(10, credits(mod, s).values().stream().mapToInt(Integer::intValue).max().orElse(0));
    }

    @Test
    void pointsAddedLaterChangeNoCredits() {
        User mod = mod(); List<User> all = students(new int[12]);
        plantation(mod, 5, 0, all); plantation(mod, 5, 0, all);
        var before = credits(mod, all); give(all.get(0), 50);
        assertEquals(before, credits(mod, all));
    }

    @Test
    void missingASeatMeansTwoTurnsForOthersAndGivingItBackInTimeCostsNothing() {
        User mod = mod(); List<User> s = students(new int[10]); Event e = plantation(mod, 5, 5, s);
        List<User> in = s.stream().filter(u -> going(e).contains(u.getId())).toList();
        User back = in.get(0), missed = in.get(1), came = in.get(2);
        var others = credits(mod, s);
        allocation.declineAfterAllocation(back, apps.findByEventAndStudent(e, back).orElseThrow());
        assertEquals(5, going(e).size(), "the first on the waiting list takes the place"); assertFalse(going(e).contains(back.getId()));
        Attendance a = new Attendance(); a.setEvent(e); a.setStudent(missed); a.setStatus(AttendanceStatus.ABSENT); a.setMethod(AttendanceMethod.MANUAL); attendance.save(a);
        var c = credits(mod, s);
        assertEquals(0, c.get(back.getId())); assertEquals(0, c.get(came.getId())); assertEquals(0, c.get(missed.getId()));
        assertEquals(others.get(s.get(9).getId()), c.get(s.get(9).getId()), "somebody else leaving changes nothing for the others");
        // the next one: both who had a seat stand behind the others. The one after that: only the one who did not come
        Event two = plantation(mod, 1, 0, List.of(back, missed, came)); assertEquals(Set.of(back.getId()), going(two), "gave it back in time, so no rest");
        Event three = plantation(mod, 1, 0, List.of(back, missed, came));
        assertEquals(Set.of(came.getId()), going(three), "back rests now, missed still rests");
        assertTrue(allocation.accountsFor(three, apps.findByEvent(three)).get(missed.getId()).rest().missed());
        Event four = plantation(mod, 1, 0, List.of(back, missed, came)); assertEquals(Set.of(missed.getId()), going(four), "waited twice, and may go again");
    }

    @Test
    void aSeatForEverybodyCostsNothing() {
        User mod = mod(); List<User> all = students(0, 0, 10, 50, 0, 0); List<User> four = all.subList(0, 4);
        plantation(mod, 1, 0, all);                                                                                       // one went, five have 10 credits now
        var before = credits(mod, all); assertEquals(5, before.values().stream().filter(x -> x == 10).count());
        assertEquals(4, going(plantation(mod, 5, 0, four)).size());
        assertEquals(before, credits(mod, all), "there was room for all four, so nobody used credits and nobody got any");
        User fresh = student(0); List<User> five = new ArrayList<>(four); five.add(fresh);
        Event e = plantation(mod, 1, 0, five); assertEquals(Set.of(fresh.getId()), going(e), "the four were there last time, so the new one goes first");
        Event f = plantation(mod, 6, 0, five); assertEquals(5, going(f).size(), "nobody is sent home while seats are free");
    }

    @Test
    void theNextOneIsForOthersOnlyInTheZoneItIsIn() {
        User mod = mod(); List<User> s = students(0, 0);
        Event here = plantation(mod, 1, 0, s); User went = s.stream().filter(u -> going(here).contains(u.getId())).findFirst().orElseThrow(), other = went == s.get(0) ? s.get(1) : s.get(0);
        Event next = plantation(mod, 1, 0, List.of(went)); assertEquals(Set.of(went.getId()), going(next), "nobody else wanted it");
        assertEquals("Palm seed plantation", allocation.accountsFor(next, apps.findByEvent(next)).get(went.getId()).rest().title());
        Event last = plantation(mod, 1, 0, List.of(went, other)); assertEquals(Set.of(other.getId()), going(last));
    }

    @Test
    void oldVolunteeringIsWrittenDownOnce() {
        User mod = mod(); List<User> all = students(0, 0, 0, 10, 25, 50, 50); Event e = plantation(mod, 5, 0, all), room = plantation(mod, 9, 0, all);
        var before = credits(mod, all);
        for (Event x : List.of(e, room)) for (EventApplication a : apps.findByEvent(x)) { a.setCredit(null); apps.save(a); }
        accounts.bookOld();
        assertTrue(apps.findByEvent(e).stream().allMatch(a -> a.getCredit() == 10)); assertTrue(apps.findByEvent(room).stream().allMatch(a -> a.getCredit() == 0));
        assertEquals(before, credits(mod, all)); assertEquals(0, accounts.bookOld());
    }

    @Test
    void theStudentSeesEveryLineOfTheAccount() {
        User mod = mod(); List<User> s = students(0, 0, 0); User u = s.get(2);
        plantation(mod, 1, 0, s); plantation(mod, 1, 0, s); plantation(mod, 1, 0, s);
        var book = accounts.book(u);
        assertEquals(0, book.get("credits")); assertEquals(3, book.get("asked")); assertEquals(1, book.get("seatsHad")); assertEquals("Palm seed plantation", book.get("rest")); assertEquals(false, book.get("restMissed"));
        @SuppressWarnings("unchecked") var lines = (List<Map<String, Object>>) book.get("lines");
        assertEquals(List.of("SEAT", "WAITED", "WAITED"), lines.stream().map(l -> l.get("what")).toList()); assertEquals(List.of(-20, 10, 10), lines.stream().map(l -> l.get("change")).toList()); assertEquals(List.of(0, 20, 10), lines.stream().map(l -> l.get("credits")).toList());
        assertEquals(List.of(), accounts.book(student(0)).get("lines"));
    }
}
