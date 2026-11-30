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
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.EventRepository events;

    /** Positions of the demo event venues. */
    static final Map<String, double[]> VENUE_POS = Map.of(
        "Adyar Eco Park, Chennai", new double[]{13.0128, 80.2600}, "GHS Saibaba Colony, Coimbatore", new double[]{11.0260, 76.9450},
        "Marina Beach, Chennai", new double[]{13.0500, 80.2824}, "Maatram Office, Chennai", new double[]{13.0418, 80.2341},
        "Pallikaranai Marsh, Chennai", new double[]{12.9380, 80.2140}, "Sathyabama University, Chennai", new double[]{12.8730, 80.2220},
        "Siruvani Road, Coimbatore", new double[]{10.9700, 76.8800}, "Anna Centenary Library, Chennai", new double[]{13.0170, 80.2410},
        "Tiruchengode villages", new double[]{11.3800, 77.8950});

    public AvailabilitySeed(@Value("${maatram.seed-demo:false}") boolean enabled, StudentProfileRepository profiles, AvailabilityRepository repo) {
        this.enabled = enabled; this.profiles = profiles; this.repo = repo;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(20)
    public void seed() {
        if (!enabled) return;
        try { placeEventsAndHomes(); outsideClaims(); }
        catch (Exception e) { log.warn("Demo travel / outside claims skipped: {}", e.getMessage()); }   // demo data must never stop the server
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

    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.ContributionRepository contributions;
    /** A few demo students claim volunteering they did with other organisations (zone in-charges check these). */
    private void outsideClaims() {
        if (contributions.findAll().stream().anyMatch(c -> c.getKind() == org.maatram.model.ContributionKind.OUTSIDE)) return;
        String[][] work = {{"NSS Unit", "NSS special camp: village cleaning"}, {"Indian Red Cross", "First-aid volunteer at the marathon"},
            {"Bhumi", "Weekend teaching for government school children"}, {"Goonj", "Flood relief kit packing"},
            {"Rotaract Club", "Blood donation camp coordination"}, {"Akshaya Patra", "Mid-day meal distribution"}};
        Random rnd = new Random(99);
        List<org.maatram.model.StudentProfile> verified = new ArrayList<>(profiles.findByStatus(org.maatram.model.ProfileStatus.VERIFIED).stream()
                .filter(p -> p.getUser().getEmail().endsWith(DemoDataSeed.DOMAIN)).toList());
        if (verified.isEmpty()) return;
        Collections.shuffle(verified, rnd);
        LocalDate today = AvailabilityService.today();
        for (var p : verified.subList(0, Math.min(40, verified.size()))) {
            String[] w = work[rnd.nextInt(work.length)];
            var c = new org.maatram.model.Contribution();
            c.setStudent(p.getUser()); c.setKind(org.maatram.model.ContributionKind.OUTSIDE); c.setCategory(org.maatram.model.ContributionCategory.OTHER);
            c.setPlace(w[0]); c.setTitle(w[1]); c.setDescription("Volunteered with " + w[0] + ".");
            c.setDate(today.minusDays(5 + rnd.nextInt(150))); c.setYear(c.getDate().getYear());
            if (rnd.nextDouble() < 0.7) c.setProofUrl("https://drive.google.com/drive/folders/demo-" + p.getId());
            contributions.save(c);
        }
    }

    /** Demo venues get their map position; demo students get a home near their college and a travel range. */
    private void placeEventsAndHomes() {
        for (var e : events.findAll()) {
            double[] v = VENUE_POS.get(e.getVenue());
            if (v != null && e.getVenueLat() == null) { e.setVenueLat(v[0]); e.setVenueLng(v[1]); events.save(e); }
        }
        Map<Long, Availability> existing = new HashMap<>();
        for (Availability a : repo.findAll()) existing.put(a.getUser().getId(), a);
        int placed = 0;
        int[] ranges = {5, 10, 10, 15, 15, 20, 20, 25, 30, 40, 50};
        for (var p : profiles.findAll()) {
            User u = p.getUser();
            if (!u.getEmail().endsWith(DemoDataSeed.DOMAIN)) continue;
            double[] c = org.maatram.service.CollegePlaces.of(p.getCollege());
            Availability a = existing.get(u.getId());
            if (c == null || (a != null && a.getTravelKm() != null)) continue;
            Random rnd = new Random(u.getId() * 104729L);
            if (rnd.nextDouble() < 0.2) continue;                                 // some have not set where they live yet
            if (a == null) { a = new Availability(); a.setUser(u); }
            double dist = rnd.nextDouble() * 14, ang = rnd.nextDouble() * 2 * Math.PI;   // within ~14 km of the college
            a.setHomeLat(Math.round((c[0] + dist / 111.0 * Math.sin(ang)) * 1e4) / 1e4);
            a.setHomeLng(Math.round((c[1] + dist / (111.0 * Math.cos(Math.toRadians(c[0]))) * Math.cos(ang)) * 1e4) / 1e4);
            a.setHomeArea("Near " + p.getCollege());
            a.setTravelKm(ranges[rnd.nextInt(ranges.length)]);
            repo.save(a); placed++;
        }
        if (placed > 0) log.info("Demo travel ranges: {} students placed near their college", placed);
    }
}
