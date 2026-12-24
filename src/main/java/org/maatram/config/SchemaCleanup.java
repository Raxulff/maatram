package org.maatram.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Removes columns the app no longer uses from databases created by older versions (works on H2 and PostgreSQL). */
@Component
@Order(0)
public class SchemaCleanup implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(SchemaCleanup.class);
    private final JdbcTemplate jdbc;
    public SchemaCleanup(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public void run(ApplicationArguments args) {
        try { jdbc.execute("ALTER TABLE contributions DROP COLUMN IF EXISTS hours"); }
        catch (Exception e) { log.warn("Could not drop contributions.hours: {}", e.getMessage()); }
        // availability used to be a weekly pattern plus busy periods; now it is just the ticked days
        for (String sql : new String[]{"ALTER TABLE availability DROP COLUMN IF EXISTS weekly", "DROP TABLE IF EXISTS availability_busy"}) {
            try { jdbc.execute(sql); } catch (Exception e) { log.warn("Schema cleanup '{}' failed: {}", sql, e.getMessage()); }
        }
        // contribution types grew (OUTSIDE): older databases only allow the original values
        for (String sql : new String[]{
                "ALTER TABLE contributions ALTER COLUMN kind SET DATA TYPE VARCHAR(20)",          // H2 stored it as a fixed ENUM
                "ALTER TABLE contributions DROP CONSTRAINT IF EXISTS contributions_kind_check"}) {  // PostgreSQL kept a CHECK list
            try { jdbc.execute(sql); } catch (Exception e) { log.debug("Schema cleanup '{}' skipped: {}", sql, e.getMessage()); }
        }
        // older contributions only had a date: give them their year so everything is year-wise
        try { jdbc.update("UPDATE contributions SET work_year = EXTRACT(YEAR FROM date) WHERE work_year IS NULL AND date IS NOT NULL"); }
        catch (Exception e) { log.warn("Could not fill contribution years: {}", e.getMessage()); }
        // attended volunteering used to be saved as "other" whatever it was, and places could be typed wrong
        try {
            for (var row : jdbc.queryForList("SELECT id, title FROM contributions WHERE source = 'APP_ATTENDANCE' AND category = 'OTHER'")) {
                var kind = org.maatram.service.EventKinds.of(String.valueOf(row.get("title")).replaceFirst("^Volunteering: ", ""), false);
                if (kind != org.maatram.model.ContributionCategory.OTHER) jdbc.update("UPDATE contributions SET category = ? WHERE id = ?", kind.name(), row.get("id"));
            }
        } catch (Exception e) { log.warn("Could not sort attended volunteering: {}", e.getMessage()); }
        try {
            for (var row : jdbc.queryForList("SELECT id, venue FROM events")) {
                String v = (String) row.get("venue"), right = org.maatram.service.PlaceNames.tidy(v);
                if (!right.equals(v)) jdbc.update("UPDATE events SET venue = ? WHERE id = ?", right, row.get("id"));
            }
        } catch (Exception e) { log.warn("Could not tidy places: {}", e.getMessage()); }
        // zones typed as "zone2" or "Zone-2" are saved the one way: "Zone 2"
        try {
            for (var row : jdbc.queryForList("SELECT id, zone FROM users WHERE zone IS NOT NULL")) {
                String z = (String) row.get("zone"), fixed = org.maatram.service.Names.zone(z);
                if (!z.equals(fixed)) jdbc.update("UPDATE users SET zone = ? WHERE id = ?", fixed, row.get("id"));
            }
        } catch (Exception e) { log.warn("Could not tidy zone names: {}", e.getMessage()); }
    }
}
