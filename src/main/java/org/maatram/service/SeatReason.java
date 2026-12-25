package org.maatram.service;

import org.maatram.allocation.Allocator.By;
import org.maatram.model.*;
import org.maatram.service.CreditService.Account;
import java.util.*;

/**
 * "Why did I get this seat?" The answer is written down at the moment the seats are given, with the numbers of that
 * moment, so it stays true whatever happens later. It is not a guess: it names the step of the seat rule that decided
 * between this student and the one on the other side of the line.
 */
public final class SeatReason {
    private SeatReason() {}
    /** There were seats for everybody. */ public static final String ROOM = "ROOM";
    /** Equal chance (see Allocator): had a seat last time, credits, the zone's, college's or year's turn, points, A to Z. */
    public static final String REST = By.REST.name(), CREDITS = By.CREDITS.name(), ZONE = By.ZONE.name(), COLLEGE = By.COLLEGE.name(), YEAR = By.YEAR.name(), POINTS = By.POINTS.name(), NAME = By.NAME.name();
    /** Had a seat last time, but all the others have one too and there was still room. */ public static final String LEFT = "LEFT";
    /** More points first: points, then who wants it more, then who said yes earlier. */ public static final String EXPERIENCE = "EXPERIENCE", WISH = "WISH", EARLIER = "EARLIER";
    /** A home visit: whoever lives nearest. */ public static final String NEAR = "NEAR";
    /** Later: moved up from the waiting list, took a free seat, added by the in-charge. */ public static final String MOVED = "MOVED", FIRST = "FIRST", ADDED = "ADDED";

    /** other: the student on the other side of the line; place counts from 1; gain: what this yes brings without a seat. */
    static String write(String by, Account me, Account other, int place, int yes, int seats, int gain) {
        int edge = other == null ? 0 : by.equals(CREDITS) ? other.credits() : by.equals(POINTS) || by.equals(EXPERIENCE) ? other.points() : 0;
        return "by=" + by + ";credits=" + me.credits() + ";points=" + me.points() + ";edge=" + edge + ";place=" + place + ";yes=" + yes + ";places=" + seats
                + ";asked=" + me.asked() + ";seats=" + me.seats() + ";missed=" + me.missed() + ";gain=" + gain;
    }
    /** The reason changed later; the numbers stay. */
    static String later(String why, String by) { return why == null ? "by=" + by : why.replaceFirst("^by=[A-Z]+", "by=" + by); }

    /** For the page: {by: "CREDITS", credits: 24, points: 23, edge: 10, place: 3, yes: 37, places: 30, asked: 3, seats: 1, missed: 0, gain: 14}; null when nothing was written down. */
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
