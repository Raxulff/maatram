package org.maatram.service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** India time helpers: the business runs in India, so every date and time shown to people is IST. */
public final class Ist {
    private Ist() {}
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM, h:mm a", Locale.ENGLISH).withZone(ZONE);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH).withZone(ZONE);
    /** "Sat 6 Dec, 9:00 AM" */
    public static String when(Instant t) { return t == null ? "" : WHEN.format(t); }
    /** "9:00 AM" */
    public static String time(Instant t) { return t == null ? "" : TIME.format(t); }
    public static LocalDate date(Instant t) { return t.atZone(ZONE).toLocalDate(); }
    public static LocalDate today() { return LocalDate.now(ZONE); }
}
