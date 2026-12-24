package org.maatram.service;

import org.maatram.model.*;
import java.util.Collection;

/**
 * Points for accepted volunteering. They make a student's seat credits grow faster (up to double, see Allocator),
 * and go first when credits are equal. Nobody needs points to get a seat.
 *   physical verification 10, tele-verification 3, palm seeds 10, school visit 10, other volunteering 15.
 *   Claimed volunteering gets the points of its type. A Maatram volunteering attended gives no points.
 */
public final class VolunteerPoints {
    private VolunteerPoints() {}
    public static int of(Contribution c) {
        if (c.getStatus() != ContributionStatus.VERIFIED) return 0;
        if (c.getKind() == ContributionKind.CURRENT || c.getSource() == ContributionSource.APP_ATTENDANCE) return 0;   // Maatram volunteering attended
        return forCategory(c.getCategory());
    }
    /** The points one accepted entry of this type is worth. */
    public static int forCategory(ContributionCategory cat) {
        if (cat == null || cat == ContributionCategory.OTHER) return 15;
        return cat == ContributionCategory.TELE_VERIFICATION ? 3 : 10;
    }
    public static int total(Collection<Contribution> cs) { int t = 0; for (Contribution c : cs) t += of(c); return t; }
    /** Eagerness as points: Low 1, Medium 2, High 3. */
    public static int eagerness(Eagerness e) { return e == null ? 2 : e.ordinal() + 1; }
}
