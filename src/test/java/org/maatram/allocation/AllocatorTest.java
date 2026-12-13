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

    // ---------------- fair draw ----------------
    static TurnCandidate t(long id, int missed, boolean noShow) { return new TurnCandidate(id, id, missed, noShow); }

    @Test void fairDrawGivesEveryoneTheSameChance() {
        // 4 students, nobody missed out yet, 1 seat: over many events each wins about a quarter of the time
        int[] wins = new int[5];
        for (long ev = 1; ev <= 4000; ev++) {
            var r = Allocator.fairDraw(List.of(t(1, 0, false), t(2, 0, false), t(3, 0, false), t(4, 0, false)), 1, 0, ev);
            wins[(int) (long) ids(r, Outcome.SELECTED).get(0)]++;
        }
        for (int i = 1; i <= 4; i++) assertTrue(wins[i] > 850 && wins[i] < 1150, "student " + i + " won " + wins[i]);
    }

    @Test void missingOutGivesMoreTicketsAndThreeMissesGuaranteeASeat() {
        assertEquals(1.0, Allocator.tickets(0, false)); assertEquals(3.0, Allocator.tickets(2, false)); assertEquals(1.5, Allocator.tickets(2, true));
        // two misses: 3 tickets against 1, so about 3 times as many wins
        int a = 0, b = 0;
        for (long ev = 1; ev <= 4000; ev++) {
            long w = ids(Allocator.fairDraw(List.of(t(1, 2, false), t(2, 0, false)), 1, 0, ev), Outcome.SELECTED).get(0);
            if (w == 1) a++; else b++;
        }
        assertTrue(a > 2 * b && a < 4 * b, a + " vs " + b);
        // three misses in a row: the seat is theirs, whatever the draw; most misses first
        for (long ev = 1; ev <= 50; ev++) {
            var r = Allocator.fairDraw(List.of(t(1, 0, false), t(2, 3, false), t(3, 5, false), t(4, 1, false)), 2, 1, ev);
            assertEquals(List.of(3L, 2L), ids(r, Outcome.SELECTED));
        }
        // a seat taken and not used: no guarantee
        var r = Allocator.fairDraw(List.of(t(1, 4, true), t(2, 3, false)), 1, 0, 7);
        assertEquals(List.of(2L), ids(r, Outcome.SELECTED));
    }

    @Test void theDrawDoesNotChangeWhenSomeoneElseJoins() {
        var before = Allocator.fairDraw(List.of(t(1, 0, false), t(2, 0, false), t(3, 0, false)), 3, 0, 99);
        var after = Allocator.fairDraw(List.of(t(1, 0, false), t(2, 0, false), t(3, 0, false), t(4, 0, false)), 4, 0, 99);
        List<Long> b = before.stream().map(Result::id).toList();
        List<Long> a = after.stream().map(Result::id).filter(id -> id != 4L).toList();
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
