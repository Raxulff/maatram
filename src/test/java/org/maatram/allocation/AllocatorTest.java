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

    // ---------------- turns ----------------
    static Turn t(long id, int count) { return new Turn(id, count, false, false, 0, "Z", "C", 2024, "S" + id); }
    static Turn t(long id, int count, boolean missed, boolean last, int points, String zone, String college, int year, String name) { return new Turn(id, count, missed, last, points, zone, college, year, name); }
    static Turn t(long id, int count, int points, String college, int year, String name) { return new Turn(id, count, false, false, points, "Z", college, year, name); }
    static List<Long> order(Collection<Turn> all) { return Allocator.line(all).stream().map(Turn::id).toList(); }

    @Test void theLowestCountGoesFirst() {
        var r = Allocator.turns(List.of(t(1, 3), t(2, 1), t(3, 0), t(4, 2)), 2, 1);
        assertEquals(List.of(3L, 2L), ids(r, Outcome.SELECTED)); assertEquals(List.of(4L), ids(r, Outcome.WAITLISTED)); assertEquals(List.of(1L), ids(r, Outcome.NOT_SELECTED));
        // too few say yes: the seats that stay free go to those who were there already
        assertEquals(List.of(3L, 2L, 4L, 1L), ids(Allocator.turns(List.of(t(1, 3), t(2, 1), t(3, 0), t(4, 2)), 9, 0), Outcome.SELECTED));
    }

    @Test void neitherPointsNorAMissedSeatChangeTheCount() {
        assertEquals(List.of(2L, 1L), order(List.of(t(1, 1, false, false, 100, "Z", "C", 2024, "A"), t(2, 0, true, true, 0, "Z", "C", 2024, "Z"))));
    }

    @Test void withTheSameCountWhoeverMissedASeatStandsBehindAndWhoeverWasThereLastTimeLetsTheOthersGo() {
        assertEquals(List.of(3L, 2L, 1L, 4L), order(List.of(t(1, 1, true, false, 90, "Z", "A", 2024, "A"), t(2, 1, false, true, 50, "Z", "B", 2024, "B"), t(3, 1, false, false, 0, "Z", "C", 2024, "C"), t(4, 2, false, false, 0, "Z", "D", 2024, "D"))));
    }

    @Test void withTheSameCountZonesCollegesAndYearsTakeTurns() {
        List<Turn> all = new ArrayList<>(); int id = 0;
        for (int z = 1; z <= 2; z++) for (int c = 0; c < (z == 1 ? 5 : 2); c++) for (int y = 2023; y <= 2026; y++) for (int i = 0; i < (c == 0 ? 20 : 4); i++) all.add(t(++id, 0, false, false, id % 7, "Z" + z, "C" + c, y, "N" + id));
        Map<Long, Turn> of = all.stream().collect(Collectors.toMap(Turn::id, x -> x));
        List<Turn> go = ids(Allocator.turns(all, 40, 0), Outcome.SELECTED).stream().map(of::get).toList();
        assertEquals(20, go.stream().filter(x -> x.zone().equals("Z1")).count(), "both zones have the same number of seats");
        for (int c = 0; c < 5; c++) { String k = "C" + c; assertEquals(4, go.stream().filter(x -> x.zone().equals("Z1") && x.college().equals(k)).count(), "a big college gets no more than a small one"); }
        for (int c = 0; c < 2; c++) { String k = "C" + c; assertEquals(10, go.stream().filter(x -> x.zone().equals("Z2") && x.college().equals(k)).count()); }
        for (int y = 2023; y <= 2026; y++) { int year = y; assertEquals(1, go.stream().filter(x -> x.zone().equals("Z1") && x.college().equals("C1") && x.year() == year).count(), "one of every year"); }
    }

    @Test void aCollegeThatHasASeatAlreadyWaitsUntilTheOthersHaveOne() {
        // 1 goes first because of the count; then it is the turn of the other college, although 2 has more points than 3
        assertEquals(List.of(1L, 3L, 2L), order(List.of(t(1, 0, 0, "A", 2024, "A"), t(2, 1, 50, "A", 2024, "B"), t(3, 1, 0, "B", 2024, "C"))));
    }

    @Test void inTheSameCollegeAndYearMorePointsThenAToZ() {
        assertEquals(List.of(4L, 2L, 3L, 1L), order(List.of(t(1, 0, 0, "C", 2024, "Zara"), t(2, 0, 10, "C", 2024, "arun"), t(3, 0, 0, "C", 2024, "Bala"), t(4, 0, 25, "C", 2024, "Yuva"))));
    }

    @Test void theReasonIsWhatReallyDecided() {
        List<Turn> line = Allocator.line(List.of(t(1, 0, 0, "A", 2024, "A"), t(2, 1, 5, "B", 2024, "B"), t(3, 1, 0, "B", 2025, "C"), t(4, 1, 0, "A", 2024, "D"), t(5, 1, 5, "B", 2024, "E"), t(6, 1, true, false, 0, "Z", "C", 2024, "F"), t(7, 2, 9, "C", 2024, "G")));
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L), line.stream().map(Turn::id).toList());
        var two = Allocator.reasons(line, 2);
        assertEquals(By.COUNT, two.get(1L)); assertEquals(By.MISSED, two.get(6L)); assertEquals(By.COUNT, two.get(7L)); assertEquals(By.COLLEGE, two.get(4L)); assertEquals(By.YEAR.name(), Allocator.reasons(line, 3).get(5L).name());
        assertEquals(By.NAME, Allocator.reasons(List.of(t(1, 0), t(2, 0)), 1).get(2L));
        assertEquals(By.REST, Allocator.reasons(Allocator.line(List.of(t(1, 1, false, true, 9, "Z", "C", 2024, "A"), t(2, 1))), 1).get(1L));
        assertEquals(By.POINTS, Allocator.reasons(Allocator.line(List.of(t(1, 0, 0, "C", 2024, "A"), t(2, 0, 9, "C", 2024, "B"))), 1).get(1L));
        assertTrue(Allocator.reasons(line, 7).isEmpty(), "a seat for everybody"); assertTrue(Allocator.reasons(line, 0).isEmpty());
    }

    /** Whatever the students are like: the lowest count first, then the steps for the same count, and the colleges of one level never drift apart. */
    @Test void theLineKeepsItsPromisesForAnyMixOfStudents() {
        java.util.Random rnd = new java.util.Random(7);
        for (int season = 0; season < 400; season++) {
            List<Turn> all = new ArrayList<>(); int n = 1 + rnd.nextInt(120), colleges = 1 + rnd.nextInt(8);
            for (int i = 0; i < n; i++) all.add(t(i, rnd.nextInt(4), rnd.nextInt(6) == 0, rnd.nextInt(5) == 0, rnd.nextInt(3) * 10, "Z" + rnd.nextInt(2), "C" + rnd.nextInt(colleges), 2023 + rnd.nextInt(4), "N" + rnd.nextInt(40)));
            List<Turn> line = Allocator.line(all);
            assertEquals(n, new HashSet<>(line).size());
            Map<String, Integer> taken = new HashMap<>();
            for (int i = 0; i < n; i++) {
                Turn x = line.get(i);
                if (i > 0) { Turn w = line.get(i - 1); assertTrue(w.count() <= x.count()); if (w.count() == x.count()) { assertTrue(!w.missed() || x.missed()); if (w.missed() == x.missed()) assertTrue(!w.last() || x.last()); } }
                String mine = x.zone() + x.college();
                for (Turn o : line.subList(i + 1, n)) if (o.count() == x.count() && o.missed() == x.missed() && o.last() == x.last() && o.zone().equals(x.zone())) assertTrue(taken.getOrDefault(mine, 0) <= taken.getOrDefault(o.zone() + o.college(), 0), "it was the turn of another college");
                taken.merge(mine, 1, Integer::sum);
            }
            List<Turn> mixed = new ArrayList<>(all); Collections.shuffle(mixed, rnd); assertEquals(line, Allocator.line(mixed), "the same students always give the same line");
        }
    }

    /** The question of the judges: 1,000 students, 50 seats. After 20 volunteering everybody has been there once, and nobody twice. */
    @Test void aThousandStudentsAndFiftySeats() {
        TurnShow.Show s = TurnShow.run(50); assertEquals(1000, s.students()); assertEquals(20, s.turns().size()); assertEquals(1, s.most());
        assertEquals(1000, s.turns().stream().flatMapToInt(Arrays::stream).distinct().count());
        for (int[] go : s.turns()) { int[] perCollege = new int[25]; for (int i : go) perCollege[i / 40]++; for (int c : perCollege) assertEquals(2, c, "every college sends two each time"); }
        assertEquals(50, s.points().stream().flatMapToInt(Arrays::stream).distinct().count(), "with the most points first it is always the same 50");
        // other numbers of seats: nobody goes a second time before everybody has gone once, except to fill the last one
        for (int seats : new int[]{30, 70, 100}) { TurnShow.Show x = TurnShow.run(seats); assertEquals((999 + seats) / seats, x.turns().size()); assertEquals(1000, x.turns().subList(0, x.turns().size() - 1).stream().flatMapToInt(Arrays::stream).distinct().count() + 1000 - seats * (x.turns().size() - 1)); }
    }

    /** Not everybody says yes every time: still nobody is forgotten, and nobody runs away from the others. */
    @Test void overManyVolunteeringsEverybodyGoesAboutAsOften() {
        java.util.Random rnd = new java.util.Random(5); int n = 60; double[] keen = new double[n]; int[] count = new int[n], yes = new int[n]; boolean[] last = new boolean[n];
        for (int i = 0; i < n; i++) keen[i] = 0.15 + 0.8 * rnd.nextDouble();
        for (int ev = 0; ev < 300; ev++) {
            List<Turn> in = new ArrayList<>();
            for (int i = 0; i < n; i++) if (rnd.nextDouble() < keen[i]) { yes[i]++; in.add(t(i, count[i], false, last[i], i % 5 == 0 ? 50 : 0, "Z", "C" + i % 7, 2023 + i % 4, "N" + i)); }
            Set<Long> go = new HashSet<>(ids(Allocator.turns(in, 8, 0), Outcome.SELECTED)); Arrays.fill(last, false);
            for (Long id : go) { int i = (int) (long) id; count[i]++; last[i] = true; }
        }
        int most = Arrays.stream(count).max().orElse(0);                                    // 2,400 seats for 60 students: 40 each
        for (int i = 0; i < n; i++) assertTrue(count[i] >= Math.min(most - 4, yes[i] * 0.85), "student " + i + " went " + count[i] + " times of " + yes[i] + ", the most was " + most);
        assertTrue(most <= 45, "nobody runs away from the others: " + most);
    }

    @Test void fiveThousandStudentsAreInLineAtOnce() {
        java.util.Random rnd = new java.util.Random(1); List<Turn> all = new ArrayList<>();
        for (int i = 0; i < 5000; i++) all.add(t(i, i % 3, false, false, rnd.nextInt(60), "Z" + i % 4, "C" + i % 160, 2023 + i % 4, "N" + i));
        assertTimeout(java.time.Duration.ofSeconds(5), () -> assertEquals(5000, Allocator.line(all).size()));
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
