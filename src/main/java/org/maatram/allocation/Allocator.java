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

    // ---------------- fair-share credits (Equal chance) ----------------
    /*
     * Everyone gets a fair share of seats over time, and volunteering makes that share bigger
     * (weighted fair sharing on top of the Fagin-Williams "fair carpool" credits).
     *  - Saying yes earns a part of a seat: 10 seats for 40 equal students = 0.25 each.
     *  - Volunteering points make credits grow faster, up to double at FULL_SPEED_POINTS. Nobody earns more than one seat at a time.
     *  - Having a seat uses 1 credit. Taking a seat and not coming uses 1 more: that chance was wasted.
     *  - Most credits first; equal credits: more points first; still equal: a random draw that comes from the
     *    event and the student only, so another student joining never changes it.
     */
    public static final int FULL_SPEED_POINTS = 50;

    public record FairCandidate(long id, long studentId, double credits, int points) {}

    /** How fast a student's credits grow: 1 without points, 2 from FULL_SPEED_POINTS on. */
    public static double speed(int points) { return 1 + Math.min(1.0, Math.max(0, points) / (double) FULL_SPEED_POINTS); }

    /** Splits the seats in proportion to the speeds; nobody gets more than 1, and together they get exactly the seats. */
    public static double[] earned(double[] speeds, int seats) {
        int n = speeds.length;
        double[] out = new double[n];
        if (seats >= n) { Arrays.fill(out, 1); return out; }
        boolean[] full = new boolean[n];
        for (int left = Math.max(0, seats); ; ) {
            double total = 0;
            for (int i = 0; i < n; i++) if (!full[i]) total += speeds[i];
            int filled = 0;
            for (int i = 0; i < n; i++) if (!full[i] && left * speeds[i] / total > 1) { full[i] = true; out[i] = 1; filled++; }
            if (filled == 0) { for (int i = 0; i < n; i++) if (!full[i]) out[i] = left * speeds[i] / total; return out; }
            left -= filled;
        }
    }

    /** What a student earned, used and wasted so far. */
    public static double credits(double fairShare, int seats, int noShows) { return round(fairShare - seats - noShows); }
    private static double round(double v) { double r = Math.round(v * 1e6) / 1e6; return r == 0 ? 0 : r; }   // the same history always ties exactly

    /** The student's own random number for this event, in [0, 1). */
    public static double draw(long eventId, long studentId) {
        return new SplittableRandom(eventId * 0x9E3779B97F4A7C15L ^ (studentId + 1) * 0xC2B2AE3D27D4EB4FL).nextDouble();
    }

    public static List<Result> fairShare(List<FairCandidate> candidates, int slots, int buffer, long eventId) {
        slots = Math.max(0, slots);
        buffer = Math.max(0, buffer);
        List<FairCandidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator.comparingDouble(FairCandidate::credits).reversed()
                .thenComparing(Comparator.comparingInt(FairCandidate::points).reversed())
                .thenComparingDouble(c -> draw(eventId, c.studentId()))
                .thenComparingLong(FairCandidate::studentId));
        List<Result> out = new ArrayList<>(sorted.size());
        int rank = 1;
        for (FairCandidate c : sorted) {
            Outcome o = rank <= slots ? Outcome.SELECTED : rank <= slots + buffer ? Outcome.WAITLISTED : Outcome.NOT_SELECTED;
            out.add(new Result(c.id(), o, rank++));
        }
        return out;
    }

    static long gapDays(Candidate c, Instant now) {
        if (c.lastAttendedAt() == null) return Long.MAX_VALUE;
        return Math.max(0, Duration.between(c.lastAttendedAt(), now).toDays());
    }
}
