package org.maatram.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * The codes behind QR attendance. Nothing is stored: every code is worked out from the secret and the clock.
 * <ul>
 * <li>the QR at the venue changes every 20 seconds, and a photo of it stops working after 2 minutes;</li>
 * <li>4 digits to call out or type, for a phone whose camera does not work, change every 2 minutes;</li>
 * <li>the student's own QR is made on the phone every 30 seconds from a key it already has, so it works without internet;</li>
 * <li>a hold remembers that this phone scanned the QR in time, so a student who still has to sign in is not late.</li>
 * </ul>
 */
@Component
public class AttendanceCodes {
    public static final long VENUE_STEP = 20_000, VENUE_VALID = 120_000;
    public static final long DIGITS_STEP = 120_000;
    public static final long OWN_STEP = 30_000, OWN_VALID = 90_000;
    public static final long HOLD_VALID = 20 * 60_000L;
    /** Two clocks are never exactly the same. */
    private static final long CLOCK = 20_000;

    /** A genuine code: which volunteering, which student (0 for the venue's QR) and when it was made. */
    public record Seen(long eventId, long studentId, long madeAt) {
        public boolean fresh(long validMs, long now) { return now - madeAt >= -CLOCK && now - madeAt <= validMs; }
    }

    private final byte[] secret;
    public AttendanceCodes(@Value("${maatram.jwt-secret}") String secret) { this.secret = ("qr:" + secret).getBytes(StandardCharsets.UTF_8); }

    private static byte[] mac(byte[] key, String text) {
        try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(key, "HmacSHA256")); return m.doFinal(text.getBytes(StandardCharsets.UTF_8)); }
        catch (java.security.GeneralSecurityException ex) { throw new IllegalStateException(ex); }
    }
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz234567";
    /** The first characters of a signature, 5 bits each: short, and safe in a link. */
    static String letters(byte[] b, int n) {
        StringBuilder s = new StringBuilder(); int buf = 0, bits = 0;
        for (byte x : b) {
            buf = (buf << 8) | (x & 255); bits += 8;
            while (bits >= 5) { if (s.length() == n) return s.toString(); s.append(LETTERS.charAt((buf >> (bits - 5)) & 31)); bits -= 5; }
        }
        return s.toString();
    }
    private static String n(long v) { return Long.toString(v, 36); }
    private static long n(String v) { return Long.parseLong(v, 36); }
    private static boolean same(String a, String b) { return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8)); }

    /** A camera reads a link (https://.../c/abc-def-ghi) or the bare code; this is the code in it. */
    public static String in(String scanned) {
        String t = scanned == null ? "" : scanned.trim().toLowerCase();
        int i = t.lastIndexOf("/c/");
        if (i >= 0) t = t.substring(i + 3);
        int end = 0;
        while (end < t.length() && (Character.isLetterOrDigit(t.charAt(end)) || t.charAt(end) == '-')) end++;
        return t.substring(0, end);
    }

    // ---------------- the QR at the venue ----------------
    public String venue(long eventId, long slot) { return n(eventId) + "-" + n(slot) + "-" + letters(mac(secret, "venue." + eventId + "." + slot), 8); }
    /** Null when it is not a genuine venue QR. */
    public Seen readVenue(String code) {
        String[] p = code.split("-");
        if (p.length != 3) return null;
        try { long e = n(p[0]), slot = n(p[1]); return same(venue(e, slot), code) ? new Seen(e, 0, slot * VENUE_STEP) : null; }
        catch (NumberFormatException ex) { return null; }
    }

    // ---------------- joining a practice run ----------------
    public String practice(long eventId) { return n(eventId) + "-" + letters(mac(secret, "practice." + eventId), 10); }
    /** The practice run this code belongs to, or null when it is not a genuine one. */
    public Long readPractice(String code) {
        String c = code == null ? "" : code.trim().toLowerCase(); String[] p = c.split("-");
        if (p.length != 2) return null;
        try { long e = n(p[0]); return same(practice(e), c) ? e : null; } catch (NumberFormatException ex) { return null; }
    }

    // ---------------- 4 digits ----------------
    public String digits(long eventId, long slot) {
        byte[] m = mac(secret, "digits." + eventId + "." + slot);
        int v = ((m[0] & 127) << 24) | ((m[1] & 255) << 16) | ((m[2] & 255) << 8) | (m[3] & 255);
        return String.format("%04d", v % 10_000);
    }
    /** The digits shown now, or the ones shown just before (someone may still be typing them). */
    public boolean digitsMatch(long eventId, String typed, long now) {
        long slot = now / DIGITS_STEP;
        String t = typed == null ? "" : typed.replaceAll("\\D", "");
        return same(digits(eventId, slot), t) || same(digits(eventId, slot - 1), t);
    }

    // ---------------- the student's own QR ----------------
    /** What the student's phone needs to make its own codes for this one volunteering. */
    public String ownKey(long eventId, long studentId) { return Base64.getUrlEncoder().withoutPadding().encodeToString(mac(secret, "own." + eventId + "." + studentId)); }
    public String own(long eventId, long studentId, long slot) {
        byte[] key = Base64.getUrlDecoder().decode(ownKey(eventId, studentId));
        return "me-" + n(eventId) + "-" + n(studentId) + "-" + n(slot) + "-" + letters(mac(key, Long.toString(slot)), 8);
    }
    /** Null when it is not a genuine student QR. */
    public Seen readOwn(String code) {
        String[] p = code.split("-");
        if (p.length != 5 || !p[0].equals("me")) return null;
        try { long e = n(p[1]), s = n(p[2]), slot = n(p[3]); return same(own(e, s, slot), code) ? new Seen(e, s, slot * OWN_STEP) : null; }
        catch (NumberFormatException ex) { return null; }
    }

    // ---------------- scanned, but not signed in yet ----------------
    public String hold(long eventId, long now) { String t = n(eventId) + "-" + n(now); return "hold-" + t + "-" + letters(mac(secret, "hold." + t), 16); }
    /** Null when it is not a genuine hold. */
    public Seen readHold(String hold) {
        String[] p = (hold == null ? "" : hold.trim()).split("-");
        if (p.length != 4 || !p[0].equals("hold")) return null;
        try { long e = n(p[1]), at = n(p[2]); return same(hold(e, at), hold.trim()) ? new Seen(e, 0, at) : null; }
        catch (NumberFormatException ex) { return null; }
    }
}
