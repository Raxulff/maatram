package org.maatram.service;

import org.maatram.allocation.Allocator.By;
import org.maatram.model.*;
import org.maatram.service.TurnService.Account;
import java.util.*;

/**
 * "Why did I get this seat?" The answer is written down at the moment the seats are given, with the numbers of that
 * moment, so it stays true whatever happens later. It is not a guess: it names the step of the seat rule that decided
 * between this student and the one on the other side of the line.
 */
public final class SeatReason {
    private SeatReason() {}
    /** There were seats for everybody. */ public static final String ROOM = "ROOM";
    /** The seats were given again, but everybody who had one is coming. */ public static final String FULL = "FULL";
    /** Equal chance (see Allocator): the count, had a seat and did not come, was there last time, the zone's, college's or year's turn, points, A to Z. */
    public static final String COUNT = By.COUNT.name(), MISSED = By.MISSED.name(), REST = By.REST.name(), ZONE = By.ZONE.name(), COLLEGE = By.COLLEGE.name(), YEAR = By.YEAR.name(), POINTS = By.POINTS.name(), NAME = By.NAME.name();
    /** The rule until 26 December 2026: had waited longer than the others. Only in what was written down then. */ public static final String CREDITS = "CREDITS";
    /** Home visits and More points first: was there last time, but all the others have a seat too and there was still room. */ public static final String LEFT = "LEFT";
    /** More points first: points, then who wants it more, then who said yes earlier. */ public static final String EXPERIENCE = "EXPERIENCE", WISH = "WISH", EARLIER = "EARLIER";
    /** A home visit: whoever lives nearest. */ public static final String NEAR = "NEAR";
    /** Later: moved up from the waiting list, took a free seat, added by the in-charge. */ public static final String MOVED = "MOVED", FIRST = "FIRST", ADDED = "ADDED";

    /** other: the student on the other side of the line; edge: their count, or their points; place counts from 1. */
    static String write(String by, Account me, Account other, int place, int yes, int seats) {
        int edge = other == null ? 0 : by.equals(COUNT) ? other.count() : by.equals(POINTS) || by.equals(EXPERIENCE) ? other.points() : 0;
        return "by=" + by + ";count=" + me.count() + ";missed=" + me.missed() + ";points=" + me.points() + ";edge=" + edge + ";place=" + place + ";yes=" + yes + ";places=" + seats;
    }
    /** One sentence for the message to somebody without a seat. The page says more. */
    static String told(String by, Account me) {
        return by.equals(COUNT) ? "It went to students who were there fewer times than you, so everybody gets a turn."
                : by.equals(MISSED) ? "You had a seat before and did not come, so the others went first."
                : by.equals(REST) ? me.rest() != null && me.rest().ahead() ? "You have a seat at " + me.rest().title() + ", so the others went first." : "You had a seat last time, so the others went first."
                : by.equals(EXPERIENCE) || by.equals(WISH) || by.equals(EARLIER) ? "Here the most experienced students went first."
                : me.count() == 0 && me.missed() == 0 ? "You have not been to one yet, so you stay among the first." : "You stay in the line for the next one.";
    }
    /** The reason changed later; the numbers stay. */
    static String later(String why, String by) { return why == null ? "by=" + by : why.replaceFirst("^by=[A-Z]+", "by=" + by); }

    /** For the page: {by: "COUNT", count: 0, missed: 0, points: 23, edge: 1, place: 3, yes: 37, places: 30}; null when nothing was written down. */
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
