package org.maatram.config;

import org.maatram.model.College;
import org.maatram.repository.CollegeRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * Loads the participating colleges and their zones (Zone 1 to 4, by location) from colleges.csv.
 * It only adds colleges that are missing, so it is safe on every start and works on any database.
 */
@Component
public class CollegeSeed implements ApplicationRunner {
    private final CollegeRepository colleges;
    public CollegeSeed(CollegeRepository colleges) { this.colleges = colleges; }

    private static String norm(String v) { return v == null ? "" : v.trim().replaceAll("\\s+", " ").toLowerCase(); }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        Set<String> have = new HashSet<>();
        for (College c : colleges.findAll()) have.add(norm(c.getName()));
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new ClassPathResource("colleges.csv").getInputStream(), StandardCharsets.UTF_8))) {
            String line = r.readLine();                                  // header
            while ((line = r.readLine()) != null) {
                int comma = line.lastIndexOf(',');
                if (comma < 1) continue;
                String name = line.substring(0, comma).trim(), zone = line.substring(comma + 1).trim();
                if (name.isEmpty() || zone.isEmpty() || !have.add(norm(name))) continue;
                colleges.save(new College(name, zone));
            }
        }
    }
}
