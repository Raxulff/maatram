package org.maatram.service;

import org.maatram.model.*;
import java.util.Collection;

/**
 * Points for accepted volunteering. Between students who waited equally long, more points go first (see Allocator). Nobody
 * needs points to get a seat, and they bring no credits.
 *   physical verification 10, tele-verification 3, palm seeds 10, school visit 10, other volunteering 15.
 *   Claimed volunteering gets the points of its type. A Maatram volunteering attended gives no points.
 */
public final class VolunteerPoints {
    private VolunteerPoints() {}
    public static int of(Contribution c) {
        return c.getStatus() != ContributionStatus.VERIFIED ? 0 : of(c.getKind(), c.getSource(), c.getCategory());
    }
    /** The points of one accepted entry. */
    public static int of(ContributionKind kind, ContributionSource source, ContributionCategory category) {
        if (kind == ContributionKind.CURRENT || source == ContributionSource.APP_ATTENDANCE) return 0;   // Maatram volunteering attended
        return forCategory(category);
    }
    /** The points one accepted entry of this type is worth. */
    public static int forCategory(ContributionCategory cat) {
        if (cat == null || cat == ContributionCategory.OTHER) return 15;
        return cat == ContributionCategory.TELE_VERIFICATION ? 3 : 10;
    }
    public static int total(Collection<Contribution> cs) { int t = 0; for (Contribution c : cs) t += of(c); return t; }
    /** The points of every student who has some. */
    public static java.util.Map<Long, Integer> byStudent(Collection<org.maatram.repository.ContributionRepository.Work> accepted) {
        java.util.Map<Long, Integer> m = new java.util.HashMap<>();
        for (var c : accepted) m.merge(c.studentId(), of(c.kind(), c.source(), c.category()), Integer::sum);
        return m;
    }
    /** Eagerness as points: Low 1, Medium 2, High 3. */
    public static int eagerness(Eagerness e) { return e == null ? 2 : e.ordinal() + 1; }
}
