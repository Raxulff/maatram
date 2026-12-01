package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/**
 * Physical verification with many homes: the drive has one seat per home, fair seats pick the students,
 * and each selected student is given one home - the nearest free one they can reach. A student sees only
 * their own home's family and address; if they drop out, the home goes to whoever takes their seat.
 */
@Service
public class HomeVisitService {
    public static final int MAX_HOMES = 500;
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
