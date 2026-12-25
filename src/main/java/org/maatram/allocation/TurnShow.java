package org.maatram.allocation;

import org.maatram.allocation.Allocator.Turn;
import java.util.*;

/**
 * For showing the seat rule to people: 1,000 students, a few seats, one volunteering after the other, and everybody always
 * says yes. The order comes from the real line of the Allocator. Next to it stands what happens when only the points count.
 */
public final class TurnShow {
    private TurnShow() {}
    /** 25 colleges with 4 years of 10 students: student i is in college i / 40 and in year (i % 40) / 10. */
    public static final int COLLEGES = 25, YEARS = 4, EACH = 10, STUDENTS = COLLEGES * YEARS * EACH, MOST = 60;
    /** Six of ten have no points yet, the others have different ones. */
    private static final int[] POINTS = {0, 0, 0, 0, 0, 0, 3, 6, 10, 10, 13, 15, 20, 25, 30, 40, 50, 60};

    /** turns: for each volunteering the students who go; the last one is where everybody has been at least once. points: the same with the most points first. */
    public record Show(int students, int colleges, int years, int seats, List<int[]> turns, List<int[]> points, int most) {}

    public static Show run(int seats) {
        Random rnd = new Random(2026); int n = STUDENTS;
        int[] points = new int[n], credits = new int[n], went = new int[n]; String[] name = new String[n]; boolean[] rest = new boolean[n];
        for (int i = 0; i < n; i++) { points[i] = rnd.nextInt(10) < 6 ? 0 : POINTS[6 + rnd.nextInt(POINTS.length - 6)]; name[i] = "" + (char) ('A' + rnd.nextInt(26)) + (char) ('a' + rnd.nextInt(26)) + i; }
        List<int[]> turns = new ArrayList<>(); int left = n;
        while (left > 0 && turns.size() < MOST) {
            List<Turn> all = new ArrayList<>(n);
            for (int i = 0; i < n; i++) all.add(new Turn(i, rest[i], credits[i], points[i], "Zone", "C" + i / (YEARS * EACH), i % (YEARS * EACH) / EACH, name[i]));
            int[] go = Allocator.line(all).stream().limit(seats).mapToInt(t -> (int) t.id()).toArray(); boolean[] in = new boolean[n];
            for (int i : go) { in[i] = true; if (went[i]++ == 0) left--; }
            for (int i = 0; i < n; i++) credits[i] = in[i] ? 0 : credits[i] + Allocator.WAIT;
            rest = in; turns.add(go);
        }
        int[] top = java.util.stream.IntStream.range(0, n).boxed().sorted(Comparator.comparingInt((Integer i) -> points[i]).reversed().thenComparing(i -> i)).limit(seats).mapToInt(i -> i).toArray();
        return new Show(n, COLLEGES, YEARS, seats, turns, Collections.nCopies(turns.size(), top), Arrays.stream(went).max().orElse(0));
    }
}
