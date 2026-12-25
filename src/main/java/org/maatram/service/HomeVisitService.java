package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Physical verification: one student for one home, private and fast.
 *  - One seat for each home. The nearest student who said yes goes; whoever did the last one stands behind the others.
 *  - Asked students answer within an hour (never at night). No answer: the next nearest is asked, by itself.
 *  - The address shows to one student only, after "I'm coming", and is gone when the visit is over. Whoever did not
 *    answer has never seen it.
 * With many homes in one drive everybody gets the nearest one that is still free; if somebody drops out, the home goes to
 * whoever takes the seat.
 */
@Service
public class HomeVisitService {
    public static final int MAX_HOMES = 500;
    /** This long to say "I'm coming". */
    public static final Duration ANSWER = Duration.ofMinutes(60);
    /** Said yes until this long after it was sent, so somebody can go the same day. */
    public static final Duration OPEN_FOR = Duration.ofHours(2);
    /** The visit can still go to somebody else until this long before it starts. */
    public static final Duration MOVE_UNTIL = Duration.ofMinutes(30);
    /** One hour from now; an hour that would end at night ends at 8 in the morning. */
    static Instant answerBy(Instant now) {
        ZonedDateTime t = now.plus(ANSWER).atZone(Ist.ZONE);
        if (t.getHour() >= 8 && t.getHour() < 22) return t.toInstant();
        return (t.getHour() >= 22 ? t.toLocalDate().plusDays(1) : t.toLocalDate()).atTime(8, 0).atZone(Ist.ZONE).toInstant();
    }
    /** Until when students can say yes to a new visit, when nobody chose a time: two hours, or half of the time that is left. */
    static Instant openUntil(Instant now, Instant start) {
        Instant by = now.plus(OPEN_FOR); return by.isBefore(start.minus(ANSWER.multipliedBy(2))) ? by : now.plus(Duration.between(now, start).dividedBy(2));
    }

    /** What a student may know about the place. state: HIDDEN until the visit is theirs, ASKED until they say they are coming, SHOWN, GONE when it is over. */
    public record Place(String state, String venue, String link, Double km) {}
    @Transactional
    public Place placeFor(Event e, EventApplication a, User student) {
        boolean mine = a != null && a.getStatus() == ApplicationStatus.SELECTED && e.getStatus() != EventStatus.PUBLISHED && e.getStatus() != EventStatus.DRAFT;
        if (mine && e.getStatus() == EventStatus.COMPLETED) return new Place("GONE", "The visit is over, the address is gone", null, null);
        if (!mine) return new Place("HIDDEN", "Address shared after you are assigned", null, null);
        HomeVisit h = hasHomes(e) ? homeOf(e, student).orElse(null) : null;
        Double lat = h == null ? e.getVenueLat() : h.getLat(), lng = h == null ? e.getVenueLng() : h.getLng();
        Double km = lat == null || lng == null ? null : distance(student, lat, lng);
        if (!a.isConfirmed()) return new Place("ASKED", "You see the address when you say you are coming", null, km);
        if (hasHomes(e)) return new Place("SHOWN", h == null ? "Your home is being assigned" : h.getFamily() + " family, " + h.getAddress(), h == null ? null : h.getMapLink(), km);
        return new Place("SHOWN", e.getVenue(), e.getLocationLink(), km);
    }
    private Double distance(User s, double lat, double lng) {
        Object[] n = AvailabilityService.nearest(availability.findByUser(s).orElse(null), profiles.findByUser(s).map(p -> CollegePlaces.of(p.getCollege())).orElse(null), lat, lng);
        return n == null ? null : Math.round((double) n[0] * 10) / 10.0;
    }
    /** How far each of these students is from the visit, or from the nearest home of the drive. Unknown places are left out. */
    public Map<Long, Double> distances(Event e, List<User> students) {
        List<double[]> at = new ArrayList<>();
        for (HomeVisit h : homes.findByEventOrderByIdAsc(e)) if (h.getLat() != null && h.getLng() != null) at.add(new double[]{h.getLat(), h.getLng()});
        if (at.isEmpty() && e.getVenueLat() != null && e.getVenueLng() != null) at.add(new double[]{e.getVenueLat(), e.getVenueLng()});
        Map<Long, Double> out = new HashMap<>();
        for (User s : students) for (double[] p : at) { Double d = distance(s, p[0], p[1]); if (d != null) out.merge(s.getId(), d, Math::min); }
        return out;
    }
    private final HomeVisitRepository homes;
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final AvailabilityRepository availability;
    private final StudentProfileRepository profiles;

    public HomeVisitService(HomeVisitRepository homes, EventRepository events, EventApplicationRepository applications,
                            AvailabilityRepository availability, StudentProfileRepository profiles) {
        this.homes = homes; this.events = events; this.applications = applications; this.availability = availability; this.profiles = profiles;
    }

    public record HomeInput(String family, String address, String mapLink) {}

    /** Replace the list of homes (only before seats are given). The drive gets one seat per home. */
    @Transactional
    public List<Map<String, Object>> setHomes(Event e, List<HomeInput> list) {
        if (e.getStatus() != EventStatus.DRAFT && e.getStatus() != EventStatus.PUBLISHED)
            throw err(HttpStatus.CONFLICT, "Homes can be changed only before seats are given");
        if (list == null || list.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "Add at least one home");
        if (list.size() > MAX_HOMES) throw err(HttpStatus.BAD_REQUEST, "At most " + MAX_HOMES + " homes in one drive");
        List<HomeVisit> made = new ArrayList<>();
        int n = 0;
        for (HomeInput h : list) {
            n++;
            String fam = clean(h.family()), addr = clean(h.address()), link = clean(h.mapLink());
            if (fam.isEmpty() || addr.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "Home " + n + ": write the family name and the address");
            if (fam.length() > 150 || addr.length() > 300) throw err(HttpStatus.BAD_REQUEST, "Home " + n + ": the name or address is too long");
            if (!link.isEmpty() && (!link.matches("(?i)^https?://\\S+$") || link.length() > 1000)) throw err(HttpStatus.BAD_REQUEST, "Home " + n + ": the map link must start with https://");
            HomeVisit v = new HomeVisit();
            v.setEvent(e); v.setFamily(fam); v.setAddress(addr); v.setMapLink(link.isEmpty() ? null : link);
            double[] pos = link.isEmpty() ? null : AvailabilityService.coordsFromLink(link);
            if (pos != null && AvailabilityService.inIndia(pos[0], pos[1])) { v.setLat(pos[0]); v.setLng(pos[1]); }
            made.add(v);
        }
        homes.deleteAll(homes.findByEventOrderByIdAsc(e));
        homes.flush();
        homes.saveAll(made);
        e.setPrivateVisit(true);
        e.setCapacity(made.size());
        if (e.getBuffer() == null || e.getBuffer() < 1) e.setBuffer(Math.max(1, (int) Math.ceil(made.size() * 0.3)));
        // the drive sits at the middle of its homes, so travel ranges still work
        double la = 0, lo = 0; int k = 0;
        for (HomeVisit v : made) if (v.getLat() != null) { la += v.getLat(); lo += v.getLng(); k++; }
        if (k > 0 && e.getVenueLat() == null) { e.setVenueLat(la / k); e.setVenueLng(lo / k); }
        events.save(e);
        return list(e);
    }

    /** Free homes of students who no longer hold a seat, and give every seated student a home. */
    @Transactional
    public void sync(Event e) {
        List<HomeVisit> all = homes.findByEventOrderByIdAsc(e);
        if (all.isEmpty()) return;
        Set<Long> seated = new LinkedHashSet<>();
        Map<Long, User> byId = new HashMap<>();
        for (EventApplication a : applications.findByEvent(e)) if (a.getStatus() == ApplicationStatus.SELECTED) { seated.add(a.getStudent().getId()); byId.put(a.getStudent().getId(), a.getStudent()); }
        Set<Long> housed = new HashSet<>();
        for (HomeVisit v : all) {
            if (v.getStudent() != null && !seated.contains(v.getStudent().getId())) { v.setStudent(null); homes.save(v); }
            else if (v.getStudent() != null) housed.add(v.getStudent().getId());
        }
        for (Long sid : seated) {
            if (housed.contains(sid)) continue;
            User s = byId.get(sid);
            double[] at = placeOf(s);
            HomeVisit best = null; double bestKm = Double.MAX_VALUE;
            for (HomeVisit v : all) {
                if (v.getStudent() != null) continue;
                double d = at == null || v.getLat() == null ? 1e6 : AvailabilityService.km(at[0], at[1], v.getLat(), v.getLng());
                if (best == null || d < bestKm) { best = v; bestKm = d; }
            }
            if (best == null) break;                                    // more seats than homes: nothing left to give
            best.setStudent(s); homes.save(best); housed.add(sid);
        }
    }

    /** Where the student usually starts from: home, then the place they said they are now, then college. */
    private double[] placeOf(User s) {
        var a = availability.findByUser(s).orElse(null);
        if (a != null && a.nowFresh()) return new double[]{a.getNowLat(), a.getNowLng()};
        if (a != null && a.hasHome()) return new double[]{a.getHomeLat(), a.getHomeLng()};
        return profiles.findByUser(s).map(p -> CollegePlaces.of(p.getCollege())).orElse(null);
    }

    /** The home assigned to this student, after making sure assignments are up to date. */
    @Transactional
    public Optional<HomeVisit> homeOf(Event e, User student) {
        if (homes.countByEvent(e) == 0) return Optional.empty();
        sync(e);
        return homes.findFirstByEventAndStudent(e, student);
    }

    public boolean hasHomes(Event e) { return homes.countByEvent(e) > 0; }

    @Transactional
    public List<Map<String, Object>> list(Event e) {
        sync(e);
        List<Map<String, Object>> out = new ArrayList<>();
        for (HomeVisit v : homes.findByEventOrderByIdAsc(e)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", v.getId()); m.put("family", v.getFamily()); m.put("address", v.getAddress()); m.put("mapLink", v.getMapLink());
            m.put("studentName", v.getStudent() == null ? null : profiles.findByUser(v.getStudent()).map(StudentProfile::getName).orElse(null));
            m.put("studentEmail", v.getStudent() == null ? null : v.getStudent().getEmail());
            out.add(m);
        }
        return out;
    }

    private static String clean(String v) { return v == null ? "" : v.trim(); }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
}
