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
 * The availability planner: students say when they are usually free and when they are busy; the office sees,
 * before publishing, how many students of the chosen zones can actually come at a given time, and which
 * days and times suit most of them.
 */
@Service
public class AvailabilityService {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final String[] SLOT_NAMES = {"Morning", "Afternoon", "Evening"};
    public static final int MAX_BUSY = 20, MAX_DAYS = 42;

    private final AvailabilityRepository repo;
    private final StudentProfileRepository profiles;
    private final CollegeRepository colleges;

    public AvailabilityService(AvailabilityRepository repo, StudentProfileRepository profiles, CollegeRepository colleges) {
        this.repo = repo; this.profiles = profiles; this.colleges = colleges;
    }

    // ---------- time helpers ----------
    public static int slotOf(int hour) { return hour < 12 ? 0 : hour < 17 ? 1 : 2; }
    public static int index(LocalDate d, int slot) { return (d.getDayOfWeek().getValue() - 1) * 3 + slot; }

    /** The weekly slots and the calendar dates (in India time) that an event from start to end touches. */
    public record Window(Set<Integer> slots, Set<LocalDate> dates) {}
    public static Window window(Instant start, Instant end) {
        if (end == null || !end.isAfter(start)) end = start.plus(1, ChronoUnit.HOURS);
        if (Duration.between(start, end).toDays() > 7) end = start.plus(7, ChronoUnit.DAYS);
        Set<Integer> slots = new TreeSet<>(); Set<LocalDate> dates = new TreeSet<>();
        for (Instant t = start; t.isBefore(end); t = t.plus(30, ChronoUnit.MINUTES)) {
            ZonedDateTime z = t.atZone(IST);
            dates.add(z.toLocalDate()); slots.add(index(z.toLocalDate(), slotOf(z.getHour())));
        }
        return new Window(slots, dates);
    }

    /** FREE (fits the weekly pattern), BUSY (inside a busy period), NOT_FREE (outside their usual free times) or UNKNOWN (not set). */
    public record Fit(String status, String reason) {}
    public static Fit fit(Availability a, Window w) {
        if (a == null) return new Fit("UNKNOWN", null);
        for (LocalDate d : w.dates()) { var b = a.busyOn(d); if (b != null) return new Fit("BUSY", b.getReason()); }
        for (int s : w.slots()) if (!a.freeAt(s)) return new Fit("NOT_FREE", null);
        return new Fit("FREE", null);
    }
    public Fit fitFor(User student, Instant start, Instant end) { return fit(repo.findByUser(student).orElse(null), window(start, end)); }

    // ---------- student side ----------
    public record BusyIn(LocalDate from, LocalDate to, String reason) {}
    public record AvailabilityRequest(String weekly, List<BusyIn> busy) {}

    public Map<String, Object> view(Availability a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("set", a != null);
        m.put("weekly", a == null ? "0".repeat(Availability.SLOTS) : a.getWeekly());
        List<Map<String, Object>> busy = new ArrayList<>();
        if (a != null) for (var b : a.getBusy()) busy.add(Map.of("from", b.getFromDate().toString(), "to", b.getToDate().toString(), "reason", b.getReason()));
        busy.sort(Comparator.comparing(x -> (String) x.get("from")));
        m.put("busy", busy);
        m.put("updatedAt", a == null ? null : a.getUpdatedAt());
        return m;
    }
    public Map<String, Object> mine(User student) { return view(repo.findByUser(student).orElse(null)); }

    @Transactional
    public Map<String, Object> save(User student, AvailabilityRequest r) {
        if (r == null || r.weekly() == null || !r.weekly().matches("[01]{" + Availability.SLOTS + "}"))
            throw bad("Choose your free times for the week.");
        List<BusyIn> in = r.busy() == null ? List.of() : r.busy();
        if (in.size() > MAX_BUSY) throw bad("You can add up to " + MAX_BUSY + " busy periods.");
        LocalDate today = LocalDate.now(IST);
        List<Availability.BusyPeriod> busy = new ArrayList<>();
        for (BusyIn b : in) {
            if (b == null || b.from() == null || b.to() == null) throw bad("Every busy period needs a start and an end date.");
            if (b.to().isBefore(b.from())) throw bad("A busy period cannot end before it starts.");
            if (ChronoUnit.DAYS.between(b.from(), b.to()) > 180) throw bad("A busy period can be at most 6 months long.");
            if (b.to().isBefore(today)) continue;                           // already over: nothing to plan around
            String reason = b.reason() == null || b.reason().isBlank() ? "Busy" : b.reason().trim();
            if (reason.length() > 60) reason = reason.substring(0, 60);
            busy.add(new Availability.BusyPeriod(b.from(), b.to(), reason));
        }
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        a.setWeekly(r.weekly());
        a.getBusy().clear(); a.getBusy().addAll(busy);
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

    /** How many students of these zones can come between start and end. */
    public Map<String, Object> check(Instant start, Instant end, String zones) {
        if (start == null) throw bad("Choose when the event starts.");
        Window w = window(start, end);
        Map<Long, Availability> all = byUser();
        int free = 0, busy = 0, notFree = 0, unknown = 0;
        Map<String, Integer> reasons = new TreeMap<>();
        List<User> pool = pool(zones);
        for (User u : pool) {
            Fit f = fit(all.get(u.getId()), w);
            switch (f.status()) {
                case "FREE" -> free++;
                case "BUSY" -> { busy++; reasons.merge(f.reason(), 1, Integer::sum); }
                case "NOT_FREE" -> notFree++;
                default -> unknown++;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("free", free); m.put("busy", busy); m.put("notFree", notFree); m.put("unknown", unknown);
        m.put("busyReasons", reasons);
        return m;
    }

    /** For each of the next days: how many students of these zones are free in the morning, afternoon and evening. */
    public Map<String, Object> heatmap(String zones, LocalDate from, int days) {
        if (from == null) from = LocalDate.now(IST).plusDays(1);
        days = Math.max(1, Math.min(MAX_DAYS, days));
        Map<Long, Availability> all = byUser();
        List<Availability> mine = new ArrayList<>();
        List<User> pool = pool(zones);
        for (User u : pool) { Availability a = all.get(u.getId()); if (a != null) mine.add(a); }
        List<Map<String, Object>> out = new ArrayList<>();
        int best = 0;
        for (int i = 0; i < days; i++) {
            LocalDate d = from.plusDays(i);
            int[] free = new int[3]; int busy = 0;
            for (Availability a : mine) {
                if (a.busyOn(d) != null) { busy++; continue; }
                for (int s = 0; s < 3; s++) if (a.freeAt(index(d, s))) free[s]++;
            }
            for (int f : free) best = Math.max(best, f);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.toString()); m.put("free", free); m.put("busy", busy);
            out.add(m);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("withAvailability", mine.size()); m.put("best", best); m.put("days", out);
        return m;
    }

    /** How many of these students have told us when they are free. */
    public long countSet(Collection<User> students) {
        Set<Long> ids = new HashSet<>(); for (Availability a : repo.findAll()) ids.add(a.getUser().getId());
        return students.stream().filter(u -> ids.contains(u.getId())).count();
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
}
