package org.maatram.service;

import org.maatram.model.User;

/** Which accounts are people, and which ones the app made itself. The email ending tells it, so nothing has to be stored. */
public final class Who {
    private Who() {}
    /** Made-up students for presentations (see DemoDataSeed). They can be given seats in a practice run. */
    public static final String SAMPLE = "@demo.maatram.invalid";
    /** Names from the participant list who have not signed up themselves yet (see StudentSeed). */
    public static final String LISTED = "@students.maatram.invalid";
    /** Somebody who tries a practice run on their own phone, without an account. */
    public static final String GUEST = "@guest.maatram.invalid";
    public static final String DELETED = "@deleted.maatram.invalid";

    private static boolean ends(User u, String domain) { return u != null && u.getEmail() != null && u.getEmail().endsWith(domain); }
    public static boolean sample(User u) { return ends(u, SAMPLE); }
    public static boolean listed(User u) { return ends(u, LISTED); }
    public static boolean guest(User u) { return ends(u, GUEST); }
    /** Not somebody to count or to list: a deleted account, the demo tour, or a guest of a practice run. */
    public static boolean hidden(User u) { return ends(u, DELETED) || guest(u) || (u != null && DemoService.isDemo(u.getEmail())); }
    /** A real person. */
    public static boolean real(User u) { return u != null && !hidden(u) && !sample(u); }
}
