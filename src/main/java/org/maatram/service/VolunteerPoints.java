package org.maatram.service;

import org.maatram.model.*;
import java.util.Collection;

/**
 * Points for accepted volunteering, used to share seats fairly: students with fewer points get seats first,
 * students who already did a lot go to the waiting list.
 *   physical verification 10 (each place), tele-verification 10, school visit 10, palm seeds 10 (each area),
 *   a Maatram event attended 10, other volunteering (also outside Maatram) 15.
 */
public final class VolunteerPoints {
    private VolunteerPoints() {}
    public static int of(Contribution c) {
        if (c.getStatus() != ContributionStatus.VERIFIED) return 0;
        if (c.getKind() == ContributionKind.OUTSIDE) return 15;
        if (c.getKind() == ContributionKind.CURRENT) return 10;
        return c.getCategory() == ContributionCategory.OTHER ? 15 : 10;
    }
    public static int total(Collection<Contribution> cs) { int t = 0; for (Contribution c : cs) t += of(c); return t; }
    /** Eagerness as points: Low 1, Medium 2, High 3. */
    public static int eagerness(Eagerness e) { return e == null ? 2 : e.ordinal() + 1; }
}
