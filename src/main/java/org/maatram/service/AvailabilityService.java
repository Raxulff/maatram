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

    // ---------- distance ----------
    public static boolean inIndia(double lat, double lng) { return lat >= 6 && lat <= 37.5 && lng >= 68 && lng <= 98; }
    /** Straight-line distance in km between two points. */
    public static double km(double lat1, double lng1, double lat2, double lng2) {
        double r = 6371, dLat = Math.toRadians(lat2 - lat1), dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }
    private static final java.util.regex.Pattern AT = java.util.regex.Pattern.compile("(?:@|[?&](?:q|ll|query|destination)=)(-?\\d{1,2}\\.\\d+),\\s*(-?\\d{1,3}\\.\\d+)");
    /** Reads the position out of a Google Maps style link (".../@13.08,80.27,15z" or "?q=13.08,80.27"), if it has one. */
    public static double[] coordsFromLink(String link) {
        if (link == null) return null;
        var m = AT.matcher(java.net.URLDecoder.decode(link, java.nio.charset.StandardCharsets.UTF_8));
        if (!m.find()) return null;
        double lat = Double.parseDouble(m.group(1)), lng = Double.parseDouble(m.group(2));
        return inIndia(lat, lng) ? new double[]{lat, lng} : null;
    }
    /** How far an event is from a student's home, and their travel range. Null when either position is unknown. */
    /** Distance to the event from the student's nearest place (home, college or where they are now) and their travel range. */
    public record Reach(double distanceKm, int travelKm, String from) { public boolean tooFar() { return travelKm > 0 && distanceKm > travelKm; } }
    /** Nearest of the student's places to a point: [km, which place]; null when no place is known. */
    static Object[] nearest(Availability a, double[] college, double lat, double lng) {
        Object[] best = null;
        if (a != null && a.hasHome()) best = pick(best, km(a.getHomeLat(), a.getHomeLng(), lat, lng), "home");
        if (college != null) best = pick(best, km(college[0], college[1], lat, lng), "college");
        if (a != null && a.nowFresh()) best = pick(best, km(a.getNowLat(), a.getNowLng(), lat, lng), "where you are now");
        return best;
    }
    private static Object[] pick(Object[] best, double d, String from) { return best == null || d < (double) best[0] ? new Object[]{d, from} : best; }
    public static Reach reach(Availability a, double[] college, Event e) {
        if (a == null || a.getTravelKm() == null || e.getVenueLat() == null || e.getVenueLng() == null) return null;
        Object[] n = nearest(a, college, e.getVenueLat(), e.getVenueLng());
        if (n == null) return null;
        return new Reach(Math.round((double) n[0] * 10) / 10.0, a.getTravelKm(), (String) n[1]);
    }
    public Reach reach(User student, Event e) {
        double[] college = profiles.findByUser(student).map(p -> CollegePlaces.of(p.getCollege())).orElse(null);
        return reach(repo.findByUser(student).orElse(null), college, e);
    }
    private static boolean within(Availability a, double[] college, Double lat, Double lng) {
        if (lat == null || lng == null || a == null || a.getTravelKm() == null || a.anywhere()) return true;
        Object[] n = nearest(a, college, lat, lng);
        return n == null || (double) n[0] <= a.getTravelKm();
    }
    private Map<Long, double[]> collegeOfVerified() {
        Map<Long, double[]> m = new HashMap<>();
        for (StudentProfile p : profiles.findByStatus(ProfileStatus.VERIFIED)) m.put(p.getUser().getId(), CollegePlaces.of(p.getCollege()));
        return m;
    }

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
    /** repeat: weekday names (e.g. SATURDAY); null keeps the current repeat days, an empty list clears them. */
    public record AvailabilityRequest(List<LocalDate> dates, List<String> repeat) {}
    static List<String> repeatNames(Availability a) { return a == null ? List.of() : a.repeat().stream().map(Enum::name).toList(); }

    public Map<String, Object> view(Availability a) {
        LocalDate today = today();
        List<String> upcoming = a == null ? List.of() : a.getDates().stream().filter(d -> !d.isBefore(today)).sorted().map(LocalDate::toString).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        List<String> repeat = repeatNames(a);
        m.put("set", !upcoming.isEmpty() || !repeat.isEmpty());
        m.put("dates", upcoming);
        m.put("repeat", repeat);
        m.put("from", today.toString());
        m.put("days", Availability.DAYS);
        m.put("updatedAt", a == null ? null : a.getUpdatedAt());
        m.put("homeArea", a == null ? null : a.getHomeArea());
        m.put("homeLat", a == null ? null : a.getHomeLat());
        m.put("homeLng", a == null ? null : a.getHomeLng());
        m.put("travelKm", a == null ? null : a.getTravelKm());
        boolean now = a != null && a.nowFresh();
        m.put("nowLat", now ? a.getNowLat() : null); m.put("nowLng", now ? a.getNowLng() : null);
        m.put("nowUntil", now ? a.getNowAt().plus(java.time.Duration.ofDays(3)) : null);
        m.put("autoJoin", a != null && Boolean.TRUE.equals(a.getAutoJoin()));
        m.put("autoEagerness", a == null || a.getAutoEagerness() == null ? "MEDIUM" : a.getAutoEagerness().name());
        return m;
    }
    /** spot = "home" (default) or "now" (where the student is at the moment, used for 3 days). */
    public record TravelRequest(String area, Double lat, Double lng, Integer km, String spot) {}
    @Transactional
    public Map<String, Object> saveTravel(User student, TravelRequest r) {
        if (r == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose how far you can travel.");
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        boolean now = "now".equalsIgnoreCase(r.spot());
        if (r.lat() != null || r.lng() != null || now) {
            if (r.lat() == null || r.lng() == null || !inIndia(r.lat(), r.lng())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That place is not in India.");
            double lat = Math.round(r.lat() * 1e4) / 1e4, lng = Math.round(r.lng() * 1e4) / 1e4;   // about 10 m: enough, and no more precise than needed
            if (now) { a.setNowLat(lat); a.setNowLng(lng); a.setNowAt(Instant.now()); }
            else {
                String area = r.area() == null || r.area().isBlank() ? "My place" : r.area().trim();
                a.setHomeArea(area.length() > 120 ? area.substring(0, 120) : area); a.setHomeLat(lat); a.setHomeLng(lng);
            }
        }
        Integer km = r.km() != null ? r.km() : a.getTravelKm();
        if (km == null || km < 0 || km > 300) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose how far you can travel, or no limit.");
        a.setTravelKm(km);
        return view(repo.save(a));
    }
    public record AutoRequest(Boolean on, Eagerness eagerness) {}
    @Transactional
    public Map<String, Object> saveAuto(User student, AutoRequest r) {
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        boolean on = r != null && Boolean.TRUE.equals(r.on());
        if (on && a.getTravelKm() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Set your travel range first.");
        a.setAutoJoin(on);
        if (r != null && r.eagerness() != null) a.setAutoEagerness(r.eagerness());
        return view(repo.save(a));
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
        Set<DayOfWeek> repeat = null;
        if (r != null && r.repeat() != null) {
            repeat = EnumSet.noneOf(DayOfWeek.class);
            for (String d : r.repeat()) {
                if (d == null || d.isBlank()) continue;
                try { repeat.add(DayOfWeek.valueOf(d.trim().toUpperCase())); }
                catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose days of the week, for example SATURDAY."); }
            }
        }
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        boolean onlyRepeat = r != null && r.dates() == null && r.repeat() != null;     // changing just the weekly days keeps the ticked dates
        if (!onlyRepeat) { a.getDates().clear(); a.getDates().addAll(dates); }
        if (repeat != null) a.setRepeat(repeat);
        a.setUpdatedAt(Instant.now());
        return view(repo.save(a));
    }

    // ---------- office side ----------
    private static String norm(String v) { return org.maatram.service.Names.key(v); }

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
    public Map<String, Object> check(Instant start, Instant end, String zones, Double lat, Double lng) {
        if (start == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose when the event starts.");
        Set<LocalDate> days = days(start, end);
        Map<Long, Availability> all = byUser();
        Map<Long, double[]> college = collegeOfVerified();
        int free = 0, notFree = 0, unknown = 0, tooFar = 0;
        List<User> pool = pool(zones);
        for (User u : pool) switch (fit(all.get(u.getId()), days)) {
            case "FREE" -> { if (within(all.get(u.getId()), college.get(u.getId()), lat, lng)) free++; else tooFar++; }
            case "NOT_FREE" -> notFree++;
            default -> unknown++;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("free", free); m.put("tooFar", tooFar); m.put("notFree", notFree); m.put("unknown", unknown);
        return m;
    }

    /** For each of the next 30 days: how many students of these zones ticked it as free. */
    public Map<String, Object> heatmap(String zones, Double lat, Double lng) {
        LocalDate today = today();
        Map<Long, Availability> all = byUser();
        List<Availability> shared = new ArrayList<>();
        Map<Long, double[]> college = collegeOfVerified();
        List<User> pool = pool(zones);
        for (User u : pool) { Availability a = all.get(u.getId()); if (a != null && a.hasUpcoming(today)) shared.add(a); }
        List<Map<String, Object>> out = new ArrayList<>();
        int best = 0;
        for (int i = 0; i < Availability.DAYS; i++) {
            LocalDate d = today.plusDays(i);
            int free = 0; for (Availability a : shared) if (a.freeOn(d) && within(a, college.get(a.getUser().getId()), lat, lng)) free++;
            best = Math.max(best, free);
            out.add(Map.of("date", d.toString(), "free", free));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("withAvailability", shared.size()); m.put("best", best); m.put("days", out);
        return m;
    }

    /**
     * The next N days (from today, India time) with how many verified students of the zone(s) are free (ticked the day
     * or always free on that weekday) and how many of those can also reach the given place.
     */
    public List<Map<String, Object>> bestDays(String zones, Double lat, Double lng, int n) {
        LocalDate today = today();
        Map<Long, Availability> all = byUser();
        Map<Long, double[]> college = collegeOfVerified();
        List<Availability> shared = new ArrayList<>();
        for (User u : pool(zones)) { Availability a = all.get(u.getId()); if (a != null && a.hasUpcoming(today)) shared.add(a); }
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            LocalDate d = today.plusDays(i);
            int free = 0, reachable = 0;
            for (Availability a : shared) if (a.freeOn(d)) { free++; if (within(a, college.get(a.getUser().getId()), lat, lng)) reachable++; }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.toString()); m.put("weekday", d.getDayOfWeek().name()); m.put("free", free); m.put("reachable", reachable);
            out.add(m);
        }
        return out;
    }

    /** How many of these students have ticked at least one coming day. */
    public long countSet(Collection<User> students) {
        LocalDate today = today();
        Set<Long> ids = new HashSet<>();
        for (Availability a : repo.findAll()) if (a.hasUpcoming(today)) ids.add(a.getUser().getId());
        return students.stream().filter(u -> ids.contains(u.getId())).count();
    }
}
