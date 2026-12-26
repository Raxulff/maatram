package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.AvailabilityRepository;
import org.maatram.repository.EventApplicationRepository.SeatTime;
import org.maatram.repository.EventRepository;
import org.maatram.repository.StudentProfileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The availability planner. Students say once when they are free (a weekday every week, or single days in the next 30)
 * and how far they can go. That one plan is used everywhere: to pick the best day for a volunteering, to tell the
 * students it suits, to say yes for them if they want, and to find somebody for a seat that is still empty.
 */
@Service
public class AvailabilityService {
    public static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final AvailabilityRepository repo;
    private final StudentProfileRepository profiles;
    private final CollegeIndex collegeIndex;
    private final SeatClash clash;
    private final EventRepository events;

    public AvailabilityService(AvailabilityRepository repo, StudentProfileRepository profiles, CollegeIndex collegeIndex, SeatClash clash, EventRepository events) {
        this.repo = repo; this.profiles = profiles; this.collegeIndex = collegeIndex; this.clash = clash; this.events = events;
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
    /** Distance to the volunteering from the student's nearest place (home, college or where they are now) and their travel range. */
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
    /** Without a travel range the distance is still told (from the college at least), and nothing is too far. */
    public static Reach reach(Availability a, double[] college, Event e) {
        if (e.getVenueLat() == null || e.getVenueLng() == null) return null;
        Object[] n = nearest(a, college, e.getVenueLat(), e.getVenueLng());
        if (n == null) return null;
        return new Reach(Math.round((double) n[0] * 10) / 10.0, a == null || a.getTravelKm() == null ? 0 : a.getTravelKm(), (String) n[1]);
    }
    private static boolean within(Availability a, double[] college, Double lat, Double lng) {
        if (lat == null || lng == null || a == null || a.getTravelKm() == null || a.anywhere()) return true;
        Object[] n = nearest(a, college, lat, lng);
        return n == null || (double) n[0] <= a.getTravelKm();
    }

    // ---------- who fits ----------
    /** One student's plan: free days, places and seats, read once and used for every volunteering on their page. */
    public record Plan(Availability days, double[] college, List<SeatTime> seats) {}
    public Plan planOf(User student) {
        return new Plan(repo.findByUser(student).orElse(null), profiles.findByUser(student).map(p -> CollegePlaces.of(p.getCollege())).orElse(null), clash.seatsOf(student));
    }
    /** Every verified student with their plan, read once. */
    public record People(List<StudentProfile> verified, Map<Long, Availability> plan, Map<Long, List<SeatTime>> seats) {}
    public People people() {
        Map<Long, Availability> plan = new HashMap<>();
        for (Availability a : repo.findAll()) plan.put(a.getUser().getId(), a);
        return new People(profiles.findByStatus(ProfileStatus.VERIFIED), plan, clash.seats());
    }
    /** How a volunteering suits one student. */
    public record Match(User user, String fit, Reach reach, boolean busy) {
        public boolean tooFar() { return reach != null && reach.tooFar(); }
        /** Free on the day, close enough, and no other seat at that time. */
        public boolean suits() { return "FREE".equals(fit) && !tooFar() && !busy; }
    }
    /** The verified students a volunteering is open to, and how it suits each of them. */
    public List<Match> matches(Event e, People all) {
        Set<LocalDate> days = days(e.getStartAt(), e.getEndAt());
        List<Match> out = new ArrayList<>();
        for (StudentProfile p : all.verified()) {
            if (!EventZones.forZone(e.getZone(), collegeIndex.zoneOf(p.getCollege()))) continue;
            Long id = p.getUser().getId(); Availability a = all.plan().get(id);
            out.add(new Match(p.getUser(), fit(a, days), reach(a, CollegePlaces.of(p.getCollege()), e), SeatClash.among(all.seats().get(id), e).isPresent()));
        }
        return out;
    }
    /** "Sat 27 Dec, 9:00 AM, 4 km from you". The distance of a home visit is not told: it would give the address away. */
    public static String whenAndWhere(Event e, Reach r) {
        return Ist.when(e.getStartAt()) + (r == null || e.homeVisit() ? "" : r.distanceKm() < 1 ? ", close to you" : ", " + Math.round(r.distanceKm()) + " km from you");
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

    /**
     * FREE (every day of the volunteering), NOT_FREE (the student has a plan and is not free then) or UNKNOWN: nothing
     * ticked yet, or the day is further away than the calendar the student can see.
     */
    public static String fit(Availability a, Set<LocalDate> days) {
        LocalDate today = today(), last = today.plusDays(Availability.DAYS - 1);
        if (a == null || !a.hasUpcoming(today)) return "UNKNOWN";
        boolean later = false;
        for (LocalDate d : days) {
            if (a.freeOn(d)) continue;
            if (!d.isAfter(last)) return "NOT_FREE";
            later = true;
        }
        return later ? "UNKNOWN" : "FREE";
    }

    // ---------- student side ----------
    /** repeat: weekday names (e.g. SATURDAY); off: days off although that weekday repeats. What is null stays as it is. */
    public record AvailabilityRequest(List<LocalDate> dates, List<String> repeat, List<LocalDate> off) {}
    static List<String> repeatNames(Availability a) { return a == null ? List.of() : a.repeat().stream().map(Enum::name).toList(); }

    public Map<String, Object> view(Availability a) {
        LocalDate today = today();
        List<String> upcoming = a == null ? List.of() : a.getDates().stream().filter(d -> !d.isBefore(today)).sorted().map(LocalDate::toString).toList();
        Map<String, Object> m = new LinkedHashMap<>();
        List<String> repeat = repeatNames(a);
        m.put("set", !upcoming.isEmpty() || !repeat.isEmpty());
        m.put("dates", upcoming);
        m.put("repeat", repeat);
        m.put("off", a == null ? List.of() : a.off().stream().filter(d -> !d.isBefore(today)).map(LocalDate::toString).toList());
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
        boolean auto = a != null && a.autoOn(today);
        m.put("autoJoin", auto);
        m.put("autoUntil", auto && a.getAutoUntil() != null ? a.getAutoUntil().toString() : null);
        m.put("autoMore", auto && moreWeek(a, today));
        m.put("autoEagerness", a == null || a.getAutoEagerness() == null ? "MEDIUM" : a.getAutoEagerness().name());
        return m;
    }
    /** spot = "home" (default), "now" (where the student is at the moment, used for 3 days) or "clear" (back from there). */
    public record TravelRequest(String area, Double lat, Double lng, Integer km, String spot) {}
    @Transactional
    public Map<String, Object> saveTravel(User student, TravelRequest r) {
        if (r == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose how far you can travel.");
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        boolean now = "now".equalsIgnoreCase(r.spot());
        if ("clear".equalsIgnoreCase(r.spot())) { a.setNowLat(null); a.setNowLng(null); a.setNowAt(null); }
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
    /** "Say yes for me" is on for this many days, then it turns off by itself. */
    public static final int AUTO_DAYS = 7;
    /** One more week can be added when this one is not longer than a week any more: so it never runs on for a month unseen. */
    private static boolean moreWeek(Availability a, LocalDate today) { return a.getAutoUntil() != null && !a.getAutoUntil().isAfter(today.plusDays(AUTO_DAYS)); }
    /** on: the switch. week: "One more week", which also switches it on again when it has just turned off. */
    public record AutoRequest(Boolean on, Eagerness eagerness, Boolean week) {}
    @Transactional
    public Map<String, Object> saveAuto(User student, AutoRequest r) {
        Availability a = repo.findByUser(student).orElseGet(() -> { Availability x = new Availability(); x.setUser(student); return x; });
        LocalDate today = today(); boolean was = a.autoOn(today), more = r != null && Boolean.TRUE.equals(r.week()), on = more || (r != null && Boolean.TRUE.equals(r.on()));
        if (on && a.getTravelKm() == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Set your travel range first.");
        if (!on) { a.setAutoUntil(null); a.setAutoToldAt(null); }
        else if (!was || a.getAutoUntil() == null) { a.setAutoUntil(today.plusDays(AUTO_DAYS)); a.setAutoToldAt(null); }
        else if (more && moreWeek(a, today)) { a.setAutoUntil(a.getAutoUntil().plusDays(AUTO_DAYS)); a.setAutoToldAt(null); }
        a.setAutoJoin(on);
        if (r != null && r.eagerness() != null) a.setAutoEagerness(r.eagerness());
        return view(repo.save(a));
    }
    public Map<String, Object> mine(User student) { return view(repo.findByUser(student).orElse(null)); }

    /** A day that has passed (the page was open overnight) or is too far ahead is left out; everything else is saved. */
    private static Set<LocalDate> inCalendar(Collection<LocalDate> days) {
        LocalDate today = today(), last = today.plusDays(Availability.DAYS - 1);
        Set<LocalDate> out = new HashSet<>();
        for (LocalDate d : days) if (d != null && !d.isBefore(today) && !d.isAfter(last)) out.add(d);
        return out;
    }
    @Transactional
    public Map<String, Object> save(User student, AvailabilityRequest r) {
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
        if (r != null && r.dates() != null) { a.getDates().clear(); a.getDates().addAll(inCalendar(r.dates())); }
        if (repeat != null) a.setRepeat(repeat);
        Set<LocalDate> off = inCalendar(r != null && r.off() != null ? r.off() : a.off());
        off.removeIf(d -> a.getDates().contains(d) || !a.repeat().contains(d.getDayOfWeek()));     // only a day that repeats can be switched off
        a.setOff(off);
        a.setUpdatedAt(Instant.now());
        return view(repo.save(a));
    }

    /** Saying yes also ticks that day, so the calendar and the answers never say different things. */
    @Transactional
    public void tick(User student, Event e) {
        Availability a = repo.findByUser(student).orElse(null);
        if (a == null || !a.hasUpcoming(today())) return;            // no plan yet: one yes must not turn all other days into "not free"
        Set<LocalDate> add = inCalendar(days(e.getStartAt(), e.getEndAt()));
        add.removeIf(a::freeOn);
        if (add.isEmpty()) return;
        a.getDates().addAll(add);
        Set<LocalDate> off = new HashSet<>(a.off()); off.removeAll(add); a.setOff(off);
        repo.save(a);
    }

    // ---------- office side ----------
    /** Verified students whose college is in one of the given zones (all zones when none are given). */
    private List<StudentProfile> pool(String zones, People all) {
        return all.verified().stream().filter(p -> EventZones.forZone(zones, collegeIndex.zoneOf(p.getCollege()))).toList();
    }

    /** How many students of these zones can come at that time: free, close enough, and without another seat. */
    public Map<String, Object> check(Instant start, Instant end, String zones, Double lat, Double lng, Long eventId) {
        if (start == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose when it starts.");
        Event e = eventId == null ? new Event() : events.findById(eventId).orElseGet(Event::new);
        Instant until = end == null || !end.isAfter(start) ? start.plus(3, ChronoUnit.HOURS) : end;
        Set<LocalDate> days = days(start, until);
        People all = people();
        int free = 0, busy = 0, notFree = 0, unknown = 0, tooFar = 0;
        List<StudentProfile> pool = pool(zones, all);
        for (StudentProfile p : pool) {
            Long id = p.getUser().getId(); Availability a = all.plan().get(id);
            switch (fit(a, days)) {
                case "FREE" -> {
                    if (all.seats().getOrDefault(id, List.of()).stream().anyMatch(s -> !s.eventId().equals(e.getId()) && SeatClash.sameTime(s.startAt(), s.endAt(), start, until))) busy++;
                    else if (within(a, CollegePlaces.of(p.getCollege()), lat, lng)) free++; else tooFar++;
                }
                case "NOT_FREE" -> notFree++;
                default -> unknown++;
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("free", free); m.put("busy", busy); m.put("tooFar", tooFar); m.put("notFree", notFree); m.put("unknown", unknown);
        return m;
    }

    private static final Set<EventStatus> PLANNED = EnumSet.of(EventStatus.PUBLISHED, EventStatus.APPLICATIONS_CLOSED, EventStatus.ALLOCATED, EventStatus.ONGOING);
    /** The days a student already has a seat. */
    private static Set<LocalDate> seatDays(List<SeatTime> seats) {
        if (seats == null) return Set.of();
        Set<LocalDate> out = new HashSet<>();
        for (SeatTime s : seats) out.addAll(days(s.startAt(), s.endAt()));
        return out;
    }
    /** For each of the next n days (India time): students of these zones who are free, and how many of them can also get there and have no seat that day. */
    private List<int[]> freeByDay(List<StudentProfile> pool, People all, Double lat, Double lng, int n) {
        LocalDate today = today();
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) out.add(new int[2]);
        for (StudentProfile p : pool) {
            Availability a = all.plan().get(p.getUser().getId());
            if (a == null || !a.hasUpcoming(today)) continue;
            boolean near = within(a, CollegePlaces.of(p.getCollege()), lat, lng);
            Set<LocalDate> taken = seatDays(all.seats().get(p.getUser().getId()));
            for (int i = 0; i < n; i++) {
                LocalDate d = today.plusDays(i);
                if (!a.freeOn(d)) continue;
                out.get(i)[0]++;
                if (near && !taken.contains(d)) out.get(i)[1]++;
            }
        }
        return out;
    }

    /** For each of the next 30 days: how many students of these zones can come, and what else is planned for them that day. */
    public Map<String, Object> heatmap(String zones, Double lat, Double lng, Long eventId) {
        LocalDate today = today();
        People all = people();
        List<StudentProfile> pool = pool(zones, all);
        Map<LocalDate, List<String>> others = new HashMap<>();
        for (EventStatus st : PLANNED) for (Event e : events.findByStatusOrderByStartAtAsc(st)) {
            if (e.getId().equals(eventId) || !EventZones.share(e.getZone(), zones)) continue;
            for (LocalDate d : days(e.getStartAt(), e.getEndAt())) others.computeIfAbsent(d, k -> new ArrayList<>()).add(e.getTitle());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        int best = 0, i = 0;
        for (int[] f : freeByDay(pool, all, lat, lng, Availability.DAYS)) {
            LocalDate d = today.plusDays(i++);
            best = Math.max(best, f[1]);
            out.add(Map.of("date", d.toString(), "free", f[1], "others", others.getOrDefault(d, List.of())));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", pool.size()); m.put("withAvailability", pool.stream().filter(p -> { Availability a = all.plan().get(p.getUser().getId()); return a != null && a.hasUpcoming(today); }).count());
        m.put("best", best); m.put("days", out);
        return m;
    }

    /**
     * The next N days (from today, India time) with how many verified students of the zone(s) are free and how many of
     * those can also reach the given place and have no other seat that day.
     */
    public List<Map<String, Object>> bestDays(String zones, Double lat, Double lng, int n) {
        LocalDate today = today();
        People all = people();
        List<Map<String, Object>> out = new ArrayList<>();
        int i = 0;
        for (int[] f : freeByDay(pool(zones, all), all, lat, lng, n)) {
            LocalDate d = today.plusDays(i++);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.toString()); m.put("weekday", d.getDayOfWeek().name()); m.put("free", f[0]); m.put("reachable", f[1]);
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
