package org.maatram.service;

import org.maatram.model.College;
import org.maatram.repository.CollegeRepository;
import org.springframework.stereotype.Component;
import java.util.HashMap;
import java.util.Map;

/**
 * College name -> zone, kept in memory (refreshed every minute) so pages that look at hundreds of students
 * do one lookup instead of one database query per student.
 */
@Component
public class CollegeIndex {
    private final CollegeRepository colleges;
    private volatile Map<String, String> zoneByKey = Map.of();
    private volatile long loadedAt = 0, loadedVersion = -1;
    /** Bumped whenever a college is saved or removed (see College), so the next lookup reloads. */
    private static final java.util.concurrent.atomic.AtomicLong VERSION = new java.util.concurrent.atomic.AtomicLong();
    public static void changed() { VERSION.incrementAndGet(); }

    public CollegeIndex(CollegeRepository colleges) { this.colleges = colleges; }

    private Map<String, String> map() {
        long v = VERSION.get();
        if (v != loadedVersion || System.currentTimeMillis() - loadedAt > 60_000) {
            Map<String, String> m = new HashMap<>();
            for (College c : colleges.findAll()) m.put(Names.key(c.getName()), c.getZone());
            zoneByKey = m; loadedAt = System.currentTimeMillis(); loadedVersion = v;
        }
        return zoneByKey;
    }
    /** Zone of a college (any spelling of its name), or null when the college is unknown. */
    public String zoneOf(String college) { return map().get(Names.key(college)); }
    /** Call after colleges change so the next lookup reloads. */
    public void refresh() { loadedAt = 0; }
}
