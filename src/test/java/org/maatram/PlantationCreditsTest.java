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
@SpringBootTest
class PlantationCreditsTest {
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired AllocationService allocation;

    private User mod() { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.MODERATOR); return users.save(u); }
    private User student(int points) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName("S"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setYear(2); p.setStatus(ProfileStatus.VERIFIED);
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
    private Map<Long, Double> credits(User mod, List<User> who) {
        Event e = new Event(); e.setTitle("Next"); e.setVenue("V"); e.setCapacity(5); e.setBuffer(0); e.setCreatedBy(mod.getId()); e.setStatus(EventStatus.PUBLISHED);
        e.setStartAt(Instant.now().plus(20, ChronoUnit.DAYS)); e.setEndAt(e.getStartAt().plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(Instant.now().plus(15, ChronoUnit.DAYS)); e = events.save(e);
        List<EventApplication> yes = new ArrayList<>();
        for (User u : who) { EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(u); a.setResponse(ApplicationResponse.ACCEPTED); yes.add(a); }
        Map<Long, Double> m = new HashMap<>(); allocation.sharesFor(e, yes).forEach((id, s) -> m.put(id, s.credits())); return m;
    }

    @Test
    void everyoneAtZeroStillGetsATurn() {
        User mod = mod(); List<User> all = students(new int[12]); Set<Long> been = new HashSet<>();
        Set<Long> one = going(plantation(mod, 5, 0, all)); assertEquals(5, one.size()); been.addAll(one);
        var c = credits(mod, all);
        for (User u : all) assertEquals(one.contains(u.getId()) ? 5 / 12.0 - 1 : 5 / 12.0, c.get(u.getId()), 1e-6);      // +42 for saying yes, a place uses 100
        Set<Long> two = going(plantation(mod, 5, 0, all)); assertTrue(Collections.disjoint(one, two), "nobody goes twice while others wait"); been.addAll(two);
        List<Long> left = all.stream().map(User::getId).filter(id -> !been.contains(id)).toList(); assertEquals(2, left.size());
        Set<Long> three = going(plantation(mod, 5, 0, all)); assertTrue(three.containsAll(left), "the two who waited longest go first"); been.addAll(three);
        assertEquals(12, been.size());
    }

    @Test
    void theFirstTimeMorePointsGoFirstAndTheOthersComeNext() {
        User mod = mod(); List<User> s = students(0, 3, 10, 10, 20, 30, 50, 100);
        Set<Long> one = going(plantation(mod, 5, 0, s));
        assertEquals(Set.of(s.get(7).getId(), s.get(6).getId(), s.get(5).getId(), s.get(4).getId()), new HashSet<>(s.subList(4, 8).stream().map(User::getId).filter(one::contains).toList()));
        assertEquals(1, s.subList(2, 4).stream().filter(u -> one.contains(u.getId())).count(), "one of the two with 10 points, by lucky draw");
        assertFalse(one.contains(s.get(0).getId())); assertFalse(one.contains(s.get(1).getId()));
        Set<Long> two = going(plantation(mod, 5, 0, s));
        for (User u : s) if (!one.contains(u.getId())) assertTrue(two.contains(u.getId()), "whoever missed the first one goes to the second, even with 0 points");
    }

    @Test
    void pointsAddedLaterNeverChangeCreditsAlreadyEarned() {
        User mod = mod(); List<User> all = students(new int[12]);
        plantation(mod, 5, 0, all); plantation(mod, 5, 0, all);
        var before = credits(mod, all);
        give(all.get(0), 50);
        assertEquals(before, credits(mod, all));
        plantation(mod, 5, 0, all);                                        // from now on student 0 earns twice as fast
        var after = credits(mod, all);
        double gain0 = after.get(all.get(0).getId()) - before.get(all.get(0).getId()), gain1 = after.get(all.get(1).getId()) - before.get(all.get(1).getId());
        assertEquals(10 / 13.0, gain0 - Math.floor(gain0), 1e-6); assertEquals(5 / 13.0, gain1 - Math.floor(gain1), 1e-6);
    }

    @Test
    void missingAPlaceCostsMoreAndGivingItBackInTimeCostsNothing() {
        User mod = mod(); List<User> s = students(new int[10]); Event e = plantation(mod, 5, 5, s);
        List<User> in = s.stream().filter(u -> going(e).contains(u.getId())).toList();
        User back = in.get(0), missed = in.get(1), came = in.get(2);
        var others = credits(mod, s);
        allocation.declineAfterAllocation(back, apps.findByEventAndStudent(e, back).orElseThrow());
        assertEquals(5, going(e).size(), "the first on the waiting list takes the place"); assertFalse(going(e).contains(back.getId()));
        Attendance a = new Attendance(); a.setEvent(e); a.setStudent(missed); a.setStatus(AttendanceStatus.ABSENT); a.setMethod(AttendanceMethod.MANUAL); attendance.save(a);
        var c = credits(mod, s);
        assertEquals(0, c.get(back.getId()), 1e-9); assertEquals(-0.5, c.get(came.getId()), 1e-9); assertEquals(-1.5, c.get(missed.getId()), 1e-9);
        assertEquals(others.get(came.getId()), c.get(came.getId()), 1e-9, "somebody else leaving changes nothing for the others");
    }

    @Test
    void enoughPlacesForAllAndANewStudent() {
        User mod = mod(); List<User> four = students(0, 0, 10, 50);
        assertEquals(4, going(plantation(mod, 5, 0, four)).size());
        for (double c : credits(mod, four).values()) assertEquals(0, c, 1e-9);                      // everybody earned a full place and used it
        List<User> seven = students(new int[7]); plantation(mod, 5, 0, seven);
        User fresh = student(0); List<User> eight = new ArrayList<>(seven); eight.add(fresh);
        Event e = plantation(mod, 5, 0, eight);
        assertTrue(going(e).contains(fresh.getId()), "a new student goes before those who just had a place");
    }

    @Test
    void oldVolunteeringIsWrittenDownOnce() {
        User mod = mod(); List<User> all = students(0, 0, 0, 10, 25, 50, 50); Event e = plantation(mod, 5, 0, all);
        var before = credits(mod, all);
        for (EventApplication a : apps.findByEvent(e)) { a.setCreditEarned(null); apps.save(a); }
        assertEquals(before, credits(mod, all));                                                     // still right before it is written down
        allocation.bookOldCredits();
        assertTrue(apps.findByEvent(e).stream().allMatch(a -> a.getCreditEarned() != null));
        give(all.get(0), 100);
        assertEquals(before, credits(mod, all));
    }
}
