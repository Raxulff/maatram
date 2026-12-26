package org.maatram.service;

import org.maatram.model.*;
import java.util.Collection;

/**
 * Points are the record of what a student did.
 *   The work: physical verification 10, tele-verification 3, palm seeds 10, school visit 10, other volunteering 15.
 *   Claimed volunteering gets the points of its type, once it is checked.
 *   A Maatram volunteering attended gives 5 for coming and the points of its work on top, so 8, 15 or 20.
 * They do not decide whose turn it is (see Allocator), except between students who are level in everything else, and where
 * the zone in-charge asks for experienced students.
 */
public final class VolunteerPoints {
    private VolunteerPoints() {}
    /** For coming to a Maatram volunteering, whatever the work is. */
    public static final int COMING = 5;
    /** What coming to a Maatram volunteering with this work gives. */
    public static int forComing(ContributionCategory work) { return COMING + forCategory(work); }
    public static int of(Contribution c) {
        return c.getStatus() != ContributionStatus.VERIFIED ? 0 : of(c.getKind(), c.getSource(), c.getCategory());
    }
    /** The points of one accepted entry. */
    public static int of(ContributionKind kind, ContributionSource source, ContributionCategory category) {
        return kind == ContributionKind.CURRENT || source == ContributionSource.APP_ATTENDANCE ? forComing(category) : forCategory(category);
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
