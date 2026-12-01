package org.maatram.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ready-made event types so a zone in-charge can set up an event in a minute. Every field can still be changed. */
public final class EventTemplates {
    private EventTemplates() {}

    private static Map<String, Object> t(String key, String title, String description, int hours, int capacity) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key); m.put("title", title); m.put("description", description);
        m.put("durationHours", hours); m.put("capacity", capacity); m.put("buffer", (int) Math.ceil(capacity * 0.3));
        return m;
    }

    public static final List<Map<String, Object>> ALL = List.of(
            t("physical_verification", "Physical verification",
                    "Visit the homes of scholarship applicants with a Maatram volunteer to check their family and study details. "
                            + "Bring your college ID, a pen, a charged phone for photos and water; dress simply and be respectful.", 6, 10),
            t("tele_verification", "Tele verification",
                    "Call scholarship applicants from the list you are given and confirm their details on the verification form. "
                            + "Bring a laptop or phone with data, earphones and a quiet place to sit; calls are made in Tamil and English.", 3, 15),
            t("palm_seed_plantation", "Palm seed plantation",
                    "Plant palm seeds along lake bunds and village roads with the local panchayat. "
                            + "Wear old clothes and slippers you can get muddy, bring a cap, water bottle and a small digging tool if you have one.", 4, 30),
            t("school_visit", "School visit",
                    "Spend the morning at a government school talking to students about higher studies and scholarships. "
                            + "Bring your college ID, a few printouts of the Maatram scholarship poster and be ready to share your own story.", 4, 8),
            t("awareness_camp", "Awareness camp",
                    "Run a stall in a village or town to tell families about Maatram scholarships and help them fill the form. "
                            + "Bring your college ID, pens, a charged phone and water; the banner and forms are given at the venue.", 5, 12),
            t("other", "Other volunteering",
                    "A Maatram activity that does not fit the other types. "
                            + "Describe what volunteers will do, where to meet and what to bring.", 3, 10));
}
