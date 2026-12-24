package org.maatram.allocation;

import org.junit.jupiter.api.Test;
import org.maatram.allocation.Allocator.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class AllocatorTest {
    static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");
    static Instant daysAgo(int d) { return NOW.minus(d, ChronoUnit.DAYS); }
    static Instant applied(int minutesAfterOpen) { return NOW.minus(10, ChronoUnit.DAYS).plus(minutesAfterOpen, ChronoUnit.MINUTES); }
    static Candidate c(long id, int contrib, int noShows, Instant last, Instant appliedAt) {
        return new Candidate(id, contrib, noShows, last, appliedAt);
    }
    static List<Result> run(List<Candidate> cs, int slots, int buffer) {
        return Allocator.allocate(cs, slots, buffer, Config.defaults(), NOW, new Random(42));
    }
    static List<Long> ids(List<Result> r, Outcome o) {
        return r.stream().filter(x -> x.outcome() == o).map(Result::id).collect(Collectors.toList());
    }

    @Test void newStudentsWithZeroContributionsRankFirst() {
        var r = run(List.of(c(1, 5, 0, daysAgo(30), applied(0)), c(2, 0, 0, null, applied(99)), c(3, 2, 0, daysAgo(10), applied(1))), 1, 0);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void morePointsFirstPicksTheExperienced() {
        List<Candidate> cs = new ArrayList<>();
        for (int i = 1; i <= 6; i++) cs.add(c(i, i * 10, 0, daysAgo(5), applied(0)));      // points 10..60
        cs.add(c(7, 70, 30, daysAgo(5), applied(0)));                                      // 70 points but 3 no-shows: 70 - 30 = 40
        var r = Allocator.allocate(cs, 2, 2, Config.defaults(), NOW, new Random(42), true);
        assertEquals(List.of(6L, 5L), ids(r, Outcome.SELECTED));
        assertEquals(List.of(4L, 7L), ids(r, Outcome.WAITLISTED).stream().sorted(Comparator.comparing(id -> id == 4L ? 0 : 1)).toList());
        // the same students with Equal chance: fewest points first
        assertEquals(List.of(1L, 2L), ids(run(cs, 2, 2), Outcome.SELECTED));
    }

    // ---------------- fair-share credits ----------------
    static FairCandidate f(long id, double credits) { return new FairCandidate(id, id, credits, 0); }

    @Test void studentsWithTheSameCreditsHaveTheSameChance() {
        int[] wins = new int[5];
        for (long ev = 1; ev <= 4000; ev++)
            wins[(int) (long) ids(Allocator.fairShare(List.of(f(1, 0), f(2, 0), f(3, 0), f(4, 0)), 1, 0, ev), Outcome.SELECTED).get(0)]++;
        for (int i = 1; i <= 4; i++) assertTrue(wins[i] > 850 && wins[i] < 1150, "student " + i + " won " + wins[i]);
    }

    @Test void theStudentFurthestBelowTheirShareGoesFirst() {
        var r = Allocator.fairShare(List.of(f(1, 0), f(2, -0.75), f(3, 1.5), f(4, 0.25)), 2, 1, 9);
        assertEquals(List.of(3L, 4L), ids(r, Outcome.SELECTED));
        assertEquals(List.of(1L), ids(r, Outcome.WAITLISTED));
        assertEquals(0.5, Allocator.credits(1.5, 1, 0)); assertEquals(-0.5, Allocator.credits(1.5, 1, 1));   // a wasted seat costs one more
        assertEquals(Allocator.credits(0.1 + 0.2, 0, 0), Allocator.credits(0.3, 0, 0));                     // the same history ties exactly
    }

    @Test void overManyVolunteeringsEveryoneGetsTheirFairShare() {
        java.util.Random rnd = new java.util.Random(5);
        double[] share = new double[60], keen = new double[60]; int[] seats = new int[60];
        for (int i = 0; i < 60; i++) keen[i] = 0.1 + 0.8 * rnd.nextDouble();
        for (long ev = 1; ev <= 200; ev++) {
            List<FairCandidate> in = new ArrayList<>();
            for (int i = 0; i < 60; i++) if (rnd.nextDouble() < keen[i]) in.add(f(i, Allocator.credits(share[i], seats[i], 0)));
            int slots = Math.min(in.size(), 3 + rnd.nextInt(15));
            for (var c : in) share[(int) c.id()] += (double) slots / in.size();   // equal points: an equal part each
            for (long id : ids(Allocator.fairShare(in, slots, 0, ev), Outcome.SELECTED)) seats[(int) id]++;
        }
        for (int i = 0; i < 60; i++) assertTrue(Math.abs(share[i] - seats[i]) < 1.5, "student " + i + " got " + seats[i] + " of " + share[i]);
    }

    @Test void volunteeringPaysOffAndNobodyIsShutOut() {
        assertEquals(1.0, Allocator.speed(0)); assertEquals(1.5, Allocator.speed(25)); assertEquals(2.0, Allocator.speed(500));
        // same credits: the student who volunteered more goes first
        assertEquals(List.of(2L), ids(Allocator.fairShare(List.of(new FairCandidate(1, 1, 0, 0), new FairCandidate(2, 2, 0, 30)), 1, 0, 4), Outcome.SELECTED));
        // 1 seat for 4 students, one of them with 50 points: he earns double, together they earn the one seat
        assertArrayEquals(new double[]{0.4, 0.2, 0.2, 0.2}, Allocator.earned(new double[]{2, 1, 1, 1}, 1), 1e-9);
        // enough seats for all: everyone earns exactly one, points take nothing from anybody; never more than one
        assertArrayEquals(new double[]{1, 1, 1}, Allocator.earned(new double[]{2, 1, 1}, 3), 1e-9);
        assertArrayEquals(new double[]{1, 0.5, 0.5}, Allocator.earned(new double[]{2, 1, 1}, 2), 1e-9);
        assertArrayEquals(new double[]{1, 2 / 3.0, 2 / 3.0, 2 / 3.0}, Allocator.earned(new double[]{2, 1, 1, 1}, 3), 1e-9);
        // 40 volunteerings, 5 seats, 10 volunteers (50 points) and 20 others: volunteers get more, the others still get plenty
        double[] earned = new double[30]; int[] seats = new int[30];
        for (long ev = 1; ev <= 40; ev++) {
            List<FairCandidate> in = new ArrayList<>(); double[] sp = new double[30];
            for (int i = 0; i < 30; i++) { in.add(new FairCandidate(i, i, Allocator.credits(earned[i], seats[i], 0), i < 10 ? 50 : 0)); sp[i] = Allocator.speed(i < 10 ? 50 : 0); }
            double[] part = Allocator.earned(sp, 5);
            for (int i = 0; i < 30; i++) earned[i] += part[i];
            for (long id : ids(Allocator.fairShare(in, 5, 0, ev), Outcome.SELECTED)) seats[(int) id]++;
        }
        for (int i = 0; i < 30; i++) assertTrue(i < 10 ? seats[i] >= 9 : seats[i] >= 4, "student " + i + " got " + seats[i]);
    }

    // ---------------- a palm seed plantation that needs 5 people ----------------
    private static final int[] POINTS = {0, 3, 10, 25, 50};

    /** The very first plantation: every combination of points for 7 students (78,125 of them), nobody has credits yet. */
    @Test void plantationOfFiveWithEveryCombinationOfPoints() {
        int n = 7; int[] ix = new int[n];
        for (int combo = 0; combo < Math.pow(POINTS.length, n); combo++) {
            for (int i = 0, c = combo; i < n; i++, c /= POINTS.length) ix[i] = POINTS[c % POINTS.length];
            List<FairCandidate> yes = new ArrayList<>();
            for (int i = 0; i < n; i++) yes.add(new FairCandidate(i, i, 0, ix[i]));
            int lowestIn = Integer.MAX_VALUE, highestOut = -1, in = 0;
            for (var r : Allocator.fairShare(yes, 5, 0, 7)) {
                int p = ix[(int) r.id()];
                if (r.outcome() == Outcome.SELECTED) { in++; lowestIn = Math.min(lowestIn, p); } else highestOut = Math.max(highestOut, p);
            }
            assertEquals(5, in); assertTrue(lowestIn >= highestOut, Arrays.toString(ix));      // equal credits: more points first
        }
    }

    /** With credits in play: the order is always credits, then points, for every pair of students. */
    @Test void creditsComeBeforePointsForEveryPair() {
        double[] credits = {-1.58, -0.58, 0, 0.42, 0.83};
        for (double ca : credits) for (double cb : credits) for (int pa : POINTS) for (int pb : POINTS) {
            long first = Allocator.fairShare(List.of(new FairCandidate(1, 1, ca, pa), new FairCandidate(2, 2, cb, pb)), 1, 0, 3).get(0).id();
            if (ca != cb) assertEquals(ca > cb ? 1 : 2, first); else if (pa != pb) assertEquals(pa > pb ? 1 : 2, first);
        }
    }

    /** 5 places, 6 to 40 students with any mix of points, all of them always say yes: everybody goes once before anybody goes twice. */
    @Test void everybodyGoesOnceBeforeAnybodyGoesTwice() {
        java.util.Random rnd = new java.util.Random(11);
        for (int season = 0; season < 3000; season++) {
            int n = 6 + rnd.nextInt(35); int[] points = new int[n], went = new int[n]; double[] earned = new double[n], speed = new double[n];
            for (int i = 0; i < n; i++) { points[i] = POINTS[rnd.nextInt(POINTS.length)]; speed[i] = Allocator.speed(points[i]); }
            for (int plantation = 1; plantation <= (n + 4) / 5; plantation++) {
                List<FairCandidate> yes = new ArrayList<>();
                for (int i = 0; i < n; i++) yes.add(new FairCandidate(i, i, Allocator.credits(earned[i], went[i], 0), points[i]));
                double[] part = Allocator.earned(speed, 5);
                for (int i = 0; i < n; i++) earned[i] += part[i];
                for (long id : ids(Allocator.fairShare(yes, 5, 0, season * 50L + plantation), Outcome.SELECTED)) went[(int) id]++;
            }
            for (int i = 0; i < n; i++) assertTrue(went[i] >= 1, "a student with " + points[i] + " points never went, " + n + " students");
        }
    }

    @Test void theOrderDoesNotChangeWhenSomeoneElseJoins() {
        List<Long> b = Allocator.fairShare(List.of(f(1, 0), f(2, 0), f(3, 0)), 3, 0, 99).stream().map(Result::id).toList();
        List<Long> a = Allocator.fairShare(List.of(f(1, 0), f(2, 0), f(3, 0), f(4, 0)), 4, 0, 99).stream().map(Result::id).filter(id -> id != 4L).toList();
        assertEquals(b, a);
    }

    @Test void capacityBufferAndRestSplit() {
        List<Candidate> cs = new ArrayList<>();
        for (int i = 1; i <= 6; i++) cs.add(c(i, i, 0, daysAgo(5), applied(0))); // contributions 1..6
        var r = run(cs, 2, 2);
        assertEquals(List.of(1L, 2L), ids(r, Outcome.SELECTED));
        assertEquals(List.of(3L, 4L), ids(r, Outcome.WAITLISTED));
        assertEquals(List.of(5L, 6L), ids(r, Outcome.NOT_SELECTED));
        assertEquals(List.of(1, 2, 3, 4, 5, 6), r.stream().map(Result::rank).toList());
    }

    @Test void noShowsCountAgainstStudent() {
        // same contributions; student 1 has 2 no-shows so student 2 ranks ahead
        var r = run(List.of(c(1, 1, 2, daysAgo(5), applied(0)), c(2, 1, 0, daysAgo(5), applied(5))), 1, 0);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void scoreIsSumOfContributionsAndNoShows() {
        // 3+0 = 3 vs 1+2 = 3 -> tie on score, falls to gap: student 2 attended longer ago
        var r = run(List.of(c(1, 3, 0, daysAgo(10), applied(0)), c(2, 1, 2, daysAgo(60), applied(9))), 1, 0);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void longerGapSinceLastAttendedRanksHigher() {
        var r = run(List.of(c(1, 2, 0, daysAgo(10), applied(0)), c(2, 2, 0, daysAgo(90), applied(5))), 1, 0);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void neverAttendedBeatsAnyGap() {
        var r = run(List.of(c(1, 2, 0, daysAgo(900), applied(0)), c(2, 2, 0, null, applied(5))), 1, 0);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void earlierApplicationWinsWhenGapEqual() {
        var r = run(List.of(c(1, 2, 0, daysAgo(30), applied(10)), c(2, 2, 0, daysAgo(30), applied(1))), 1, 0);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void randomTiebreakIsDeterministicPerSeedAndVariesAcrossSeeds() {
        List<Candidate> cs = new ArrayList<>();
        for (int i = 1; i <= 8; i++) cs.add(c(i, 0, 0, null, applied(0))); // fully tied
        var a = Allocator.allocate(cs, 4, 0, Config.defaults(), NOW, new Random(7));
        var b = Allocator.allocate(cs, 4, 0, Config.defaults(), NOW, new Random(7));
        assertEquals(a, b);
        Set<List<Long>> seen = new HashSet<>();
        for (long seed = 0; seed < 20; seed++)
            seen.add(ids(Allocator.allocate(cs, 4, 0, Config.defaults(), NOW, new Random(seed)), Outcome.SELECTED));
        assertTrue(seen.size() > 1, "different seeds should produce different tiebreaks");
    }

    @Test void weightsAreConfigurable() {
        // student 1: 2 contributions, 0 no-shows. student 2: 0 contributions, 1 no-show.
        var cs = List.of(c(1, 2, 0, null, applied(0)), c(2, 0, 1, null, applied(0)));
        var heavyNoShow = Allocator.allocate(cs, 1, 0, new Config(1.0, 5.0), NOW, new Random(1));
        assertEquals(List.of(1L), ids(heavyNoShow, Outcome.SELECTED));
        var defaults = Allocator.allocate(cs, 1, 0, Config.defaults(), NOW, new Random(1));
        assertEquals(List.of(2L), ids(defaults, Outcome.SELECTED));
    }

    @Test void zeroSlotsAndEmptyInput() {
        assertTrue(run(List.of(), 5, 2).isEmpty());
        var r = run(List.of(c(1, 0, 0, null, applied(0)), c(2, 0, 0, null, applied(1))), 0, 1);
        assertEquals(1, ids(r, Outcome.WAITLISTED).size());
        assertEquals(1, ids(r, Outcome.NOT_SELECTED).size());
        assertTrue(ids(r, Outcome.SELECTED).isEmpty());
    }

    @Test void doesNotMutateInput() {
        List<Candidate> cs = new ArrayList<>(List.of(c(2, 3, 0, null, applied(0)), c(1, 0, 0, null, applied(0))));
        List<Candidate> copy = new ArrayList<>(cs);
        run(cs, 1, 0);
        assertEquals(copy, cs);
    }

    @org.junit.jupiter.api.Test
    void eagernessBreaksTiesButNeverBeatsFairness() {
        java.time.Instant now = java.time.Instant.parse("2026-06-01T00:00:00Z");
        var early = java.time.Instant.parse("2026-05-01T00:00:00Z");
        var late = java.time.Instant.parse("2026-05-20T00:00:00Z");
        var cands = java.util.List.of(
                new Allocator.Candidate(1, 0, 0, null, early, 0),   // new student, LOW, applied first
                new Allocator.Candidate(2, 0, 0, null, late, 2),    // new student, HIGH, applied later
                new Allocator.Candidate(3, 3, 0, null, early, 2));  // HIGH but already has 3 contributions
        var r = Allocator.allocate(cands, 1, 1, Allocator.Config.defaults(), now, new java.util.Random(7));
        org.junit.jupiter.api.Assertions.assertEquals(2, r.get(0).id(), "among equals, the more eager student goes first");
        org.junit.jupiter.api.Assertions.assertEquals(1, r.get(1).id(), "eagerness never lifts someone above a fairer candidate");
        org.junit.jupiter.api.Assertions.assertEquals(3, r.get(2).id());
    }
}
