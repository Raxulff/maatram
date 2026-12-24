package org.maatram.service;

import org.maatram.allocation.Allocator;
import org.maatram.model.*;
import org.maatram.service.AllocationService.Share;
import java.util.*;

/**
 * "Why did I get this seat?" The answer is written down at the moment the seats are given, with the numbers of that
 * moment, so it stays true whatever happens later. It is not a guess: it names the step of the seat rule that decided
 * between this student and the one on the other side of the line.
 */
public final class SeatReason {
    private SeatReason() {}
    /** There were seats for everybody. */ public static final String ROOM = "ROOM";
    /** Equal chance: credits, then points, then the draw. */ public static final String CREDITS = "CREDITS", POINTS = "POINTS", DRAW = "DRAW";
    /** More points first: points, then who wants it more, then who said yes earlier. */ public static final String EXPERIENCE = "EXPERIENCE", WISH = "WISH", EARLIER = "EARLIER";
    /** Later: moved up from the waiting list, took a free seat, added by the in-charge. */ public static final String MOVED = "MOVED", FIRST = "FIRST", ADDED = "ADDED";

    /** One student at that moment. */
    record Numbers(int credits, int points, int score, int wish, Share share) {}

    /** place counts from 1; seats is how many there were for these students. */
    static String write(List<Allocator.Result> order, int place, int seats, boolean experienced, Map<Long, Numbers> of) {
        Allocator.Result me = order.get(place - 1);
        Numbers m = of.get(me.id());
        boolean in = place <= seats;
        Numbers other = order.size() <= seats || seats < 1 ? null : of.get(order.get(in ? seats : seats - 1).id());        // the first one without a seat, or the last one with a seat
        String by; int edge = 0;
        if (order.size() <= seats) by = ROOM;
        else if (experienced) {
            by = other == null || m.score() != other.score() ? EXPERIENCE : m.wish() != other.wish() ? WISH : EARLIER;
            edge = other == null ? 0 : other.points();
        } else {
            by = other == null || m.credits() != other.credits() ? CREDITS : m.points() != other.points() ? POINTS : DRAW;
            edge = other == null ? 0 : by.equals(POINTS) ? other.points() : other.credits();
        }
        Share s = m.share();
        return "by=" + by + ";credits=" + m.credits() + ";points=" + m.points() + ";edge=" + edge + ";place=" + place + ";yes=" + order.size() + ";places=" + seats
                + (s == null ? "" : ";asked=" + s.asked() + ";seats=" + s.seats() + ";missed=" + s.noShows());
    }
    /** The reason changed later; the numbers stay. */
    static String later(String why, String by) { return why == null ? "by=" + by : why.replaceFirst("^by=[A-Z]+", "by=" + by); }

    /** For the page: {by: "CREDITS", credits: 84, points: 23, edge: 40, place: 3, yes: 37, places: 30, asked: 3, seats: 1, missed: 0}; null when nothing was written down. */
    public static Map<String, Object> read(EventApplication a) {
        if (a == null || a.getWhy() == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        for (String part : a.getWhy().split(";")) {
            int i = part.indexOf('=');
            if (i < 1) continue;
            String v = part.substring(i + 1);
            m.put(part.substring(0, i), v.matches("-?\\d+") ? (Object) Integer.valueOf(v) : v);
        }
        return m;
    }
}
