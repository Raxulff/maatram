package org.maatram.config;

import org.maatram.model.Availability;
import org.maatram.model.User;
import org.maatram.repository.AvailabilityRepository;
import org.maatram.repository.StudentProfileRepository;
import org.maatram.service.AvailabilityService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.*;

/**
 * Demo availability (SEED_DEMO=true): most demo students tick their free days in the next 30 days (weekend people,
 * weekday people, flexible ones); colleges with exams coming up tick nothing during the exam weeks. Demo students
 * whose ticked days have all passed get new ones on the next start, so the demo always looks current.
 */
@Component
public class AvailabilitySeed {
    private static final Logger log = LoggerFactory.getLogger(AvailabilitySeed.class);
    private final boolean enabled;
    private final StudentProfileRepository profiles;
    private final AvailabilityRepository repo;

    public AvailabilitySeed(@Value("${maatram.seed-demo:false}") boolean enabled, StudentProfileRepository profiles, AvailabilityRepository repo) {
        this.enabled = enabled; this.profiles = profiles; this.repo = repo;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(20)
    public void seed() {
        if (!enabled) return;
        LocalDate today = AvailabilityService.today();
        Map<Long, Availability> existing = new HashMap<>();
        for (Availability a : repo.findAll()) existing.put(a.getUser().getId(), a);
        Map<Long, String> collegeOf = new HashMap<>();
        List<User> demo = new ArrayList<>();
        for (var p : profiles.findAll()) {
            User u = p.getUser();
            if (!u.getEmail().endsWith(DemoDataSeed.DOMAIN)) continue;
            Availability a = existing.get(u.getId());
            if (a != null && a.hasUpcoming(today)) continue;
            demo.add(u); collegeOf.put(u.getId(), p.getCollege());
        }
        if (demo.isEmpty()) return;
        // about a third of the colleges have exams in the coming weeks (same colleges every time)
        Map<String, LocalDate[]> exams = new HashMap<>();
        Random cr = new Random(7);
        for (String c : new TreeSet<>(collegeOf.values()))
            if (cr.nextDouble() < 0.35) { LocalDate s = today.plusDays(4 + cr.nextInt(18)); exams.put(c, new LocalDate[]{s, s.plusDays(6 + cr.nextInt(8))}); }
        int saved = 0;
        for (User u : demo) {
            Random rnd = new Random(u.getId() * 7919L + today.toEpochDay() / 30);
            if (rnd.nextDouble() < 0.15) continue;                                // some students have not ticked anything yet
            double kind = rnd.nextDouble();
            LocalDate[] ex = exams.get(collegeOf.get(u.getId()));
            Availability a = existing.getOrDefault(u.getId(), null);
            if (a == null) { a = new Availability(); a.setUser(u); }
            a.getDates().clear();
            for (int i = 0; i < Availability.DAYS; i++) {
                LocalDate d = today.plusDays(i);
                if (ex != null && !d.isBefore(ex[0]) && !d.isAfter(ex[1])) continue;  // exam weeks: not free
                boolean weekend = d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY;
                double p = kind < 0.45 ? (weekend ? 0.85 : 0.08)                 // weekend volunteers
                         : kind < 0.70 ? (weekend ? 0.55 : 0.35)                 // some weekdays too
                         : kind < 0.88 ? 0.5                                     // flexible
                         : (d.getDayOfWeek() == DayOfWeek.SUNDAY ? 0.6 : 0.02);  // rarely free
                if (rnd.nextDouble() < p) a.getDates().add(d);
            }
            if (a.getDates().isEmpty()) continue;
            a.setUpdatedAt(java.time.Instant.now().minusSeconds(3600L * rnd.nextInt(24 * 10)));
            repo.save(a); saved++;
        }
        log.info("Demo availability: {} students ticked their free days, {} colleges with exams coming up", saved, exams.size());
    }
}
