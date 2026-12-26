package org.maatram.allocation;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Pure allocation function: no I/O, no clock, no global randomness.
 *
 * Ranking (ascending = better):
 *  1. contributionWeight * verifiedContributions + noShowWeight * unexcusedNoShows(last 6 months)
 *  2. eagerness for this event, higher first (HIGH=2, MEDIUM=1, LOW=0)
 *  3. days since last attended, longer gap first (never attended = longest)
 *  4. appliedAt, earlier first
 *  5. random tiebreak (from the supplied Random)
 */
public final class Allocator {
    private Allocator() {}

    public record Config(double contributionWeight, double noShowWeight) {
        public static Config defaults() { return new Config(1.0, 1.0); }
    }

    public record Candidate(long id, int verifiedContributions, int unexcusedNoShows,
                            Instant lastAttendedAt, Instant appliedAt, int eagerness) {
        /** Without an eagerness answer a student counts as MEDIUM. */
        public Candidate(long id, int verifiedContributions, int unexcusedNoShows, Instant lastAttendedAt, Instant appliedAt) {
            this(id, verifiedContributions, unexcusedNoShows, lastAttendedAt, appliedAt, 1);
        }
    }

    public enum Outcome { SELECTED, WAITLISTED, NOT_SELECTED }

    /** rank is 1-based position in the final ordering. */
    public record Result(long id, Outcome outcome, int rank) {}

    public static List<Result> allocate(List<Candidate> candidates, int slots, int buffer,
                                        Config config, Instant now, Random random) {
        return allocate(candidates, slots, buffer, config, now, random, false);
    }

    /**
     * morePointsFirst: the zone in-charge wants experienced students. Then the order is
     *  1. points minus missed-seat points, higher first   2. eagerness   3. appliedAt   4. random tiebreak.
     */
    public static List<Result> allocate(List<Candidate> candidates, int slots, int buffer,
                                        Config config, Instant now, Random random, boolean morePointsFirst) {
        slots = Math.max(0, slots);
        buffer = Math.max(0, buffer);
        // Draw random keys in input order first so results are deterministic for a given seed and input order.
        Map<Long, Double> tie = new HashMap<>();
        for (Candidate c : candidates) tie.put(c.id(), random.nextDouble());

        Comparator<Candidate> experienced = Comparator
                .comparingDouble((Candidate c) -> config.noShowWeight() * c.unexcusedNoShows()
                        - config.contributionWeight() * c.verifiedContributions())
                .thenComparing(Comparator.comparingInt(Candidate::eagerness).reversed())
                .thenComparing(Candidate::appliedAt)
                .thenComparingDouble(c -> tie.get(c.id()));
        Comparator<Candidate> order = morePointsFirst ? experienced : Comparator
                .comparingDouble((Candidate c) -> config.contributionWeight() * c.verifiedContributions()
                        + config.noShowWeight() * c.unexcusedNoShows())
                .thenComparing(Comparator.comparingInt(Candidate::eagerness).reversed())
                .thenComparing(Comparator.comparingLong((Candidate c) -> gapDays(c, now)).reversed())
                .thenComparing(Candidate::appliedAt)
                .thenComparingDouble(c -> tie.get(c.id()));

        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort(order);

        List<Result> out = new ArrayList<>(sorted.size());
        int rank = 1;
        for (Candidate c : sorted) {
            Outcome o = rank <= slots ? Outcome.SELECTED : rank <= slots + buffer ? Outcome.WAITLISTED : Outcome.NOT_SELECTED;
            out.add(new Result(c.id(), o, rank++));
        }
        return out;
    }

    // ---------------- turns (Equal chance) ----------------
    /*
     * Everybody gets a turn, however many students there are:
     *  1. Lowest count first. The count says how often a student was at a volunteering (see TurnService). So everybody goes
     *     once before anybody goes twice, and seats that stay free go to those who went already.
     *  2. The same count: whoever had a seat and did not come stands behind the others, and whoever was there last time
     *     lets the others go first.
     *  3. Still the same: the zones take turns, in each zone the colleges, in each college the years.
     *  4. The same there too: more volunteering points, then the names from A to Z.
     * If everybody always says yes, 1,000 students and 50 seats take 20 volunteering until everybody has been there once,
     * and nobody twice (see TurnShow).
     */
    /** One student in the line. count: how often they went; missed: had a seat and did not come; last: was there last time; year: the year they joined college. */
    public record Turn(long id, int count, boolean missed, boolean last, int points, String zone, String college, int year, String name) {}
    /** What decided between two students. */
    public enum By { COUNT, MISSED, REST, ZONE, COLLEGE, YEAR, POINTS, NAME }

    private static final Comparator<Turn> LINE = Comparator.comparingInt(Turn::count).thenComparing(Turn::missed).thenComparing(Turn::last);
    private static final Comparator<Turn> EQUALS = Comparator.comparingInt(Turn::points).reversed().thenComparing(Turn::name, String.CASE_INSENSITIVE_ORDER).thenComparingLong(Turn::id);

    private static final class Count { int n; }
    /** A student with three counters: how many of the same zone, college and year already stand in the line. */
    private record Spot(Turn t, Count zone, Count college, Count year) {
        void take() { zone.n++; college.n++; year.n++; }
        boolean before(Spot o) {
            int d = Integer.compare(zone.n, o.zone.n); if (d == 0) d = Integer.compare(college.n, o.college.n); if (d == 0) d = Integer.compare(year.n, o.year.n);
            return (d == 0 ? EQUALS.compare(t, o.t) : d) < 0;
        }
        /** What decides between two students who both still wait. */
        By against(Spot o) {
            return t.count() != o.t.count() ? By.COUNT : t.missed() != o.t.missed() ? By.MISSED : t.last() != o.t.last() ? By.REST : zone.n != o.zone.n ? By.ZONE : college.n != o.college.n ? By.COLLEGE : year.n != o.year.n ? By.YEAR
                    : t.points() != o.t.points() ? By.POINTS : By.NAME;
        }
    }
    private static List<Spot> spots(List<Turn> all) {
        Map<String, Count> n = new HashMap<>(); List<Spot> out = new ArrayList<>(all.size());
        for (Turn t : all) {
            String z = "z" + t.zone(), c = z + "/" + t.college();
            out.add(new Spot(t, n.computeIfAbsent(z, k -> new Count()), n.computeIfAbsent(c, k -> new Count()), n.computeIfAbsent(c + "/" + t.year(), k -> new Count())));
        }
        return out;
    }

    /** The whole line, first to last. */
    public static List<Turn> line(Collection<Turn> all) {
        List<Turn> sorted = new ArrayList<>(all), out = new ArrayList<>(all.size());
        sorted.sort(LINE.thenComparing(EQUALS));
        List<Spot> spots = spots(sorted);
        for (int i = 0, j; i < spots.size(); i = j) {
            // everybody who is level so far; of each college and year only the first one can be next
            Map<Count, Deque<Spot>> groups = new LinkedHashMap<>();
            for (j = i; j < spots.size() && LINE.compare(sorted.get(i), sorted.get(j)) == 0; j++) groups.computeIfAbsent(spots.get(j).year(), k -> new ArrayDeque<>()).add(spots.get(j));
            while (!groups.isEmpty()) {
                Spot best = null;
                for (Deque<Spot> g : groups.values()) if (best == null || g.peek().before(best)) best = g.peek();
                Deque<Spot> g = groups.get(best.year()); g.poll(); if (g.isEmpty()) groups.remove(best.year());
                best.take(); out.add(best.t());
            }
        }
        return out;
    }

    /**
     * What decided for each student: whoever has a seat is compared with the first one without, whoever has none with the
     * last one who has. Empty when there was a seat for everybody.
     */
    public static Map<Long, By> reasons(List<Turn> line, int slots) {
        Map<Long, By> out = new HashMap<>();
        if (slots < 1 || line.size() <= slots) return out;
        List<Spot> spots = spots(line); Spot last = spots.get(slots - 1), next = spots.get(slots);
        for (int i = 0; i < slots; i++) {
            Spot s = spots.get(i); out.put(s.t().id(), s.against(next));
            if (i == slots - 1) for (Spot o : spots.subList(slots, spots.size())) out.put(o.t().id(), last.against(o));
            s.take();
        }
        return out;
    }

    public static List<Result> turns(Collection<Turn> all, int slots, int buffer) { return results(line(all).stream().map(Turn::id).toList(), slots, buffer); }
    /** Seats for the first ones, then the waiting list, then the others. */
    public static List<Result> results(List<Long> order, int slots, int buffer) {
        slots = Math.max(0, slots); buffer = Math.max(0, buffer);
        List<Result> out = new ArrayList<>(order.size());
        int rank = 1;
        for (Long id : order) {
            Outcome o = rank <= slots ? Outcome.SELECTED : rank <= slots + buffer ? Outcome.WAITLISTED : Outcome.NOT_SELECTED;
            out.add(new Result(id, o, rank++));
        }
        return out;
    }

    static long gapDays(Candidate c, Instant now) {
        if (c.lastAttendedAt() == null) return Long.MAX_VALUE;
        return Math.max(0, Duration.between(c.lastAttendedAt(), now).toDays());
    }
}
