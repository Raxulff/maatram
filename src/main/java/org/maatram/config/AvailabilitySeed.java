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
import java.time.LocalDate;
import java.util.*;

/**
 * Demo availability (SEED_DEMO=true), after the demo students exist: most demo students say when they are free
 * (weekend people, evening people, flexible ones), some colleges have semester exams coming up, a few students travel.
 * Only demo students without availability are filled, so it is safe on every start.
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

    private static String pattern(Random rnd) {
        char[] w = "0".repeat(Availability.SLOTS).toCharArray();
        double kind = rnd.nextDouble();
        for (int day = 0; day < 7; day++) for (int s = 0; s < 3; s++) {
            boolean weekend = day >= 5;
            double p = kind < 0.40 ? (weekend ? 0.9 : s == 2 ? 0.2 : 0.03)          // weekend volunteers
                     : kind < 0.72 ? (weekend ? (s == 2 ? 0.4 : 0.6) : s == 2 ? 0.7 : 0.05)   // after-college evenings
                     : kind < 0.88 ? 0.6                                           // flexible
                     : (day == 6 && s == 0 ? 0.9 : 0.05);                          // rarely free
            if (rnd.nextDouble() < p) w[day * 3 + s] = '1';
        }
        return new String(w);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(20)
    public void seed() {
        if (!enabled) return;
        Set<Long> done = new HashSet<>();
        for (Availability a : repo.findAll()) done.add(a.getUser().getId());
        List<User> demo = new ArrayList<>();
        Map<Long, String> collegeOf = new HashMap<>();
        for (var p : profiles.findAll())
            if (p.getUser().getEmail().endsWith(DemoDataSeed.DOMAIN) && !done.contains(p.getUser().getId())) { demo.add(p.getUser()); collegeOf.put(p.getUser().getId(), p.getCollege()); }
        if (demo.isEmpty()) return;
        demo.sort(Comparator.comparing(User::getEmail));
        Random rnd = new Random(7);
        LocalDate today = LocalDate.now(AvailabilityService.IST);
        // about a third of the colleges have semester exams in the coming weeks
        Map<String, LocalDate[]> exams = new HashMap<>();
        for (String c : new TreeSet<>(collegeOf.values()))
            if (rnd.nextDouble() < 0.35) { LocalDate s = today.plusDays(4 + rnd.nextInt(24)); exams.put(c, new LocalDate[]{s, s.plusDays(7 + rnd.nextInt(8))}); }
        int saved = 0;
        for (User u : demo) {
            if (rnd.nextDouble() < 0.15) continue;                              // some students have not told us yet
            Availability a = new Availability(); a.setUser(u); a.setWeekly(pattern(rnd));
            LocalDate[] ex = exams.get(collegeOf.get(u.getId()));
            if (ex != null && rnd.nextDouble() < 0.85) a.getBusy().add(new Availability.BusyPeriod(ex[0], ex[1], "Semester exams"));
            if (rnd.nextDouble() < 0.08) { LocalDate s = today.plusDays(2 + rnd.nextInt(30)); a.getBusy().add(new Availability.BusyPeriod(s, s.plusDays(2 + rnd.nextInt(4)), "Travel")); }
            if (rnd.nextDouble() < 0.06) { LocalDate s = today.plusDays(1 + rnd.nextInt(30)); a.getBusy().add(new Availability.BusyPeriod(s, s.plusDays(1 + rnd.nextInt(3)), "Practicals")); }
            a.setUpdatedAt(java.time.Instant.now().minusSeconds(3600L * rnd.nextInt(24 * 20)));
            repo.save(a); saved++;
        }
        log.info("Demo availability: {} students, {} colleges with exams coming up", saved, exams.size());
    }
}
