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

    static long gapDays(Candidate c, Instant now) {
        if (c.lastAttendedAt() == null) return Long.MAX_VALUE;
        return Math.max(0, Duration.between(c.lastAttendedAt(), now).toDays());
    }
}
