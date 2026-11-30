package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.AvailabilityRepository;
import org.maatram.repository.CollegeRepository;
import org.maatram.repository.StudentProfileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The availability planner: students tick the days they are free in the next 30 days; the office sees, before
 * publishing, how many students of the chosen zones are free on each day and on the day it picked.
 */
@Service
public class AvailabilityService {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final AvailabilityRepository repo;
    private final StudentProfileRepository profiles;
    private final CollegeRepository colleges;

    public AvailabilityService(AvailabilityRepository repo, StudentProfileRepository profiles, CollegeRepository colleges) {
        this.repo = repo; this.profiles = profiles; this.colleges = colleges;
    }

    public static LocalDate today() { return LocalDate.now(IST); }

    /** The calendar days (India time) an event from start to end touches; at most a week. */
    public static Set<LocalDate> days(Instant start, Instant end) {
        LocalDate first = start.atZone(IST).toLocalDate();
        LocalDate last = end == null || !end.isAfter(start) ? first : end.minusSeconds(1).atZone(IST).toLocalDate();
        if (ChronoUnit.DAYS.between(first, last) > 6) last = first.plusDays(6);
        Set<LocalDate> out = new TreeSet<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) out.add(d);
        return out;
    }

    /** FREE (ticked every day of the event), NOT_FREE (has ticked days, but not these) or UNKNOWN (has not ticked anything). */
    public static String fit(Availability a, Set<LocalDate> days) {
        if (a == null || !a.hasUpcoming(today())) return "UNKNOWN";
        for (LocalDate d : days) if (!a.freeOn(d)) return "NOT_FREE";
        return "FREE";
    }
    public String fitFor(User student, Instant start, Instant end) { return fit(repo.findByUser(student).orElse(null), days(start, end)); }

    // ---------- student side ----------
    public record AvailabilityRequest(List<LocalDate> dates) {}

    public Map<String, Object> view(Availability a) {
        LocalDate today = today();
        List<String> upcoming = a == null ? List.of() : a.getDates().stream().filter(d -> !d.isBefore(today)).sorted().map(LocalDate::toString).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("set", !upcoming.isEmpty());
        m.put("dates", upcoming);
        m.put("from", today.toString());
        m.put("days", Availability.DAYS);
        m.put("updatedAt", a == null ? null : a.getUpdatedAt());
        return m;
    }
    public Map<String, Object> mine(User student) { return view(repo.findByUser(student).orElse(null)); }

    @Transactional
    public Map<String, Object> save(User student, AvailabilityRequest r) {
        LocalDate today = today(), last = today.plusDays(Availability.DAYS - 1);
        Set<LocalDate> dates = new HashSet<>();
        if (r != null && r.dates() != null) for (LocalDate d : r.dates()) {
            if (d == null) continue;
            if (d.isBefore(today) || d.isAfter(last)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose days from today up to " + Availability.DAYS + " days ahead.");
            dates.add(d);
        }
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        a.getDates().clear(); a.getDates().addAll(dates);
        a.setUpdatedAt(Instant.now());
        return view(repo.save(a));
    }

    // ---------- office side ----------
    private static String norm(String v) { return v == null ? "" : v.trim().replaceAll("\\s+", " ").toLowerCase(); }

    /** Verified students whose college is in one of the given zones (all zones when none are given). */
    public List<User> pool(String zones) {
        Map<String, String> zoneOfCollege = new HashMap<>();
        for (College c : colleges.findAll()) zoneOfCollege.put(norm(c.getName()), c.getZone());
        List<User> out = new ArrayList<>();
        for (StudentProfile p : profiles.findByStatus(ProfileStatus.VERIFIED))
            if (EventZones.forZone(zones, zoneOfCollege.get(norm(p.getCollege())))) out.add(p.getUser());
        return out;
    }
    private Map<Long, Availability> byUser() {
        Map<Long, Availability> m = new HashMap<>();
        for (Availability a : repo.findAll()) m.put(a.getUser().getId(), a);
        return m;
    }

    /** How many students of these zones are free on the event's day(s). */
    public Map<String, Object> check(Instant start, Instant end, String zones) {
        if (start == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose when the event starts.");
        Set<LocalDate> days = days(start, end);
        Map<Long, Availability> all = byUser();
        int free = 0, notFree = 0, unknown = 0;
        List<User> pool = pool(zones);
        for (User u : pool) switch (fit(all.get(u.getId()), days)) {
            case "FREE" -> free++;
            case "NOT_FREE" -> notFree++;
            default -> unknown++;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("free", free); m.put("notFree", notFree); m.put("unknown", unknown);
        return m;
    }

    /** For each of the next 30 days: how many students of these zones ticked it as free. */
    public Map<String, Object> heatmap(String zones) {
        LocalDate today = today();
        Map<Long, Availability> all = byUser();
        List<Availability> shared = new ArrayList<>();
        List<User> pool = pool(zones);
        for (User u : pool) { Availability a = all.get(u.getId()); if (a != null && a.hasUpcoming(today)) shared.add(a); }
        List<Map<String, Object>> out = new ArrayList<>();
        int best = 0;
        for (int i = 0; i < Availability.DAYS; i++) {
            LocalDate d = today.plusDays(i);
            int free = 0; for (Availability a : shared) if (a.freeOn(d)) free++;
            best = Math.max(best, free);
            out.add(Map.of("date", d.toString(), "free", free));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("withAvailability", shared.size()); m.put("best", best); m.put("days", out);
        return m;
    }

    /** How many of these students have ticked at least one coming day. */
    public long countSet(Collection<User> students) {
        LocalDate today = today();
        Set<Long> ids = new HashSet<>();
        for (Availability a : repo.findAll()) if (a.hasUpcoming(today)) ids.add(a.getUser().getId());
        return students.stream().filter(u -> ids.contains(u.getId())).count();
    }
}
