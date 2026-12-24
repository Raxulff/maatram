package org.maatram.service;

import org.maatram.model.ContributionCategory;
import org.maatram.model.Event;
import java.util.regex.Pattern;

/** What kind of work a volunteering is, read from its name: the templates and everyday names are enough to tell. */
public final class EventKinds {
    private EventKinds() {}
    private static final Pattern PALM = Pattern.compile("\\b(palm|seeds?|sapling|saplings|tree|trees|plantation|planting)\\b"),
            TELE = Pattern.compile("\\b(tele|phone|calls?|calling)\\b"), HOME = Pattern.compile("\\b(physical|home visits?|field)\\b"), SCHOOL = Pattern.compile("\\b(schools?)\\b");

    public static ContributionCategory of(Event e) { return of(e.getTitle(), e.homeVisit()); }
    public static ContributionCategory of(String title, boolean homeVisit) {
        String t = title == null ? "" : title.toLowerCase(java.util.Locale.ROOT).replace('-', ' ');
        if (homeVisit) return ContributionCategory.PHYSICAL_VERIFICATION;
        if (PALM.matcher(t).find()) return ContributionCategory.PALM_SEED;
        if (TELE.matcher(t).find()) return ContributionCategory.TELE_VERIFICATION;
        if (HOME.matcher(t).find()) return ContributionCategory.PHYSICAL_VERIFICATION;
        return SCHOOL.matcher(t).find() ? ContributionCategory.SCHOOL_VISIT : ContributionCategory.OTHER;
    }
}
