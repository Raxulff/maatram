package org.maatram.service;

import org.maatram.allocation.Allocator;
import org.maatram.allocation.Allocator.Candidate;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.repository.EventApplicationRepository.SeatTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class AllocationService {
    public static final int NO_SHOW_WINDOW_DAYS = 183; // ~6 months

    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final StudentProfileRepository profiles;
    private final ContributionRepository contributions;
    private final AttendanceRepository attendance;
    private final UserRepository users;
    private final AuditLogRepository audit;
    private final NotificationRepository notifications;
    private final SeatClash clash;
    private final Allocator.Config config;

    public AllocationService(EventRepository events, EventApplicationRepository applications,
                             StudentProfileRepository profiles, ContributionRepository contributions,
                             AttendanceRepository attendance, UserRepository users, AuditLogRepository audit,
                             NotificationRepository notifications, SeatClash clash,
                             @Value("${maatram.allocation.contribution-weight:1.0}") double contributionWeight,
                             @Value("${maatram.allocation.no-show-weight:1.0}") double noShowWeight) {
        this.events = events; this.applications = applications; this.profiles = profiles;
        this.contributions = contributions; this.attendance = attendance; this.users = users;
        this.audit = audit; this.notifications = notifications; this.clash = clash;
        this.config = new Allocator.Config(contributionWeight, noShowWeight);
    }

    /** Student id -> a seat somewhere else at that time. A practice run takes nobody's time. */
    private Map<Long, SeatTime> busyAt(Event e) { return e.practice() ? Map.of() : clash.at(e); }
    private Optional<SeatTime> elsewhere(User student, Event e) { return e.practice() ? Optional.empty() : clash.of(student, e); }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private Event event(Long id) { return events.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more")); }
    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank()) throw err(HttpStatus.BAD_REQUEST, "A reason is required for every override");
        return reason.trim();
    }
    private void notifyUser(User u, String type, Event e, String msg) {
        notifications.save(new Notification(u.getId(), type, e.getId(), msg));
    }
    private static final Set<String> ASKED = Set.of("ALLOCATION_SELECTED", "ALLOCATION_WAITLISTED", "PROMOTED", "MANUAL_ADD", "CONFIRM_REMINDER", "OPEN_SEAT", "STILL_FREE", "EVENT_UPDATED", "SEAT_RELEASED");
    /** The student has answered: what we asked about this volunteering does not pop up again. */
    void settled(User u, Event e) {
        for (Notification n : notifications.findByUserIdAndEventIdAndReadAtIsNull(u.getId(), e.getId())) if (ASKED.contains(n.getType())) { n.setReadAt(Instant.now()); notifications.save(n); }
    }
    private void log(Long actor, String action, Event e, String before, String after, String reason) {
        audit.save(new AuditLog(actor, action, "event", e.getId(), before, after, reason));
    }

    // ---------------- seat confirmation ----------------

    /**
     * A new selection: the student must confirm by min(now+48h, start-24h); when that leaves less than 6 hours,
     * min(now+6h, start-2h). If even that is not in the future, no confirmation is needed.
     */
    public static void startConfirm(EventApplication a, Event e, Instant now) {
        a.setConfirmedAt(null); a.setRemindedAt(null); a.setDayBeforeAt(null); a.setReleasedAt(null);
        Instant start = e.getStartAt();
        Instant by = min(now.plus(48, ChronoUnit.HOURS), start.minus(24, ChronoUnit.HOURS));
        if (by.isBefore(now.plus(6, ChronoUnit.HOURS))) by = min(now.plus(6, ChronoUnit.HOURS), start.minus(2, ChronoUnit.HOURS));
        if (!by.isAfter(now)) { a.setConfirmBy(null); a.setConfirmedAt(now); }
        else a.setConfirmBy(by);
    }
    private static Instant min(Instant a, Instant b) { return a.isBefore(b) ? a : b; }
    private static String confirmNote(EventApplication a) {
        return a.getConfirmBy() == null || a.getConfirmedAt() != null ? "" : " Confirm your seat by " + Ist.when(a.getConfirmBy()) + ", or it goes to the next student.";
    }

    /** The student confirms they are coming. */
    @Transactional
    public EventApplication confirm(User student, Long eventId) {
        Event e = event(eventId);
        EventApplication a = applications.findByEventAndStudent(e, student).orElse(null);
        if (a == null || a.getStatus() != ApplicationStatus.SELECTED) throw err(HttpStatus.CONFLICT, "You do not have a seat at this volunteering");
        elsewhere(student, e).ifPresent(o -> { throw err(HttpStatus.CONFLICT, "You also have a seat at " + o.title() + " at that time. Tap Can't come at the one you will miss."); });
        if (a.getConfirmedAt() == null) {
            a.setConfirmedAt(Instant.now());
            applications.save(a);
            log(student.getId(), "SEAT_CONFIRMED", e, null, "student=" + student.getId(), null);
        }
        settled(student, e);
        return a;
    }

    /** The day or time changed after seats were given: everybody with a seat is asked again whether they can come. */
    void askAgain(Event e) {
        for (EventApplication a : applications.findByEvent(e)) {
            if (a.getStatus() != ApplicationStatus.SELECTED) continue;
            startConfirm(a, e, Instant.now());
            applications.save(a);
            notifyUser(a.getStudent(), "EVENT_UPDATED", e, e.getTitle() + " moved to " + Ist.when(e.getStartAt()) + "." + (a.isAwaitingConfirm() ? " Can you still come?" + confirmNote(a) : " Please check that you can still come."));
        }
    }

    /** The seat was not confirmed in time: give it to the next student on the waitlist. */
    @Transactional
    public void releaseUnconfirmed(EventApplication a) {
        Event e = a.getEvent();
        if (a.getStatus() != ApplicationStatus.SELECTED || a.getConfirmedAt() != null) return;
        a.setStatus(ApplicationStatus.WITHDRAWN); a.setResponse(ApplicationResponse.DECLINED); a.setReleasedAt(Instant.now());
        applications.save(a);
        log(null, "SEAT_RELEASED", e, "student=" + a.getStudent().getId() + " SELECTED",
                "student=" + a.getStudent().getId() + " WITHDRAWN", "Not confirmed in time");
        notifyUser(a.getStudent(), "SEAT_RELEASED", e, "Your seat for " + e.getTitle() + " was given to the next student because it was not confirmed in time.");
        promoteNext(e, "Spot freed: student " + a.getStudent().getId() + " did not confirm");
    }

    /**
     * Fairness penalty used to rank candidates: each no-show in the last 6 months counts 10; each late drop (giving up a
     * seat less than 24 hours before the start) counts 5, i.e. half a no-show, because the seat could still be refilled.
     */
    private int penalty(User s, Instant windowStart) {
        int noShows = (int) attendance.countByStudentAndStatusAndMarkedAtAfter(s, AttendanceStatus.ABSENT, windowStart);
        int lateDrops = (int) applications.countByStudentAndLateDropTrueAndEvent_StartAtAfter(s, windowStart);
        return noShows * 10 + lateDrops * 5;
    }

    // ---------------- run allocation ----------------

    /** Accepted-volunteering points of every student (see VolunteerPoints). */
    public Map<Long, Integer> pointsByStudent() {
        Map<Long, Integer> m = new HashMap<>();
        for (var c : contributions.accepted()) m.merge(c.studentId(), VolunteerPoints.of(c.kind(), c.source(), c.category()), Integer::sum);
        return m;
    }

    /**
     * The "who's going" board: everyone who said yes, in the order seats are given. Before allocation it shows the
     * order the allocation would use right now; after, the real result. Only name and college are shown.
     */
    public List<Map<String, Object>> board(Event e, User viewer) {
        List<EventApplication> all = applications.findByEvent(e);
        Map<Long, Integer> points = pointsByStudent();
        Map<Long, StudentProfile> profileOf = new HashMap<>();
        for (StudentProfile p : profiles.findByUserIn(all.stream().map(EventApplication::getStudent).toList())) profileOf.put(p.getUser().getId(), p);
        List<Map<String, Object>> rows = new ArrayList<>();
        boolean allocated = EnumSet.of(EventStatus.ALLOCATED, EventStatus.ONGOING, EventStatus.COMPLETED).contains(e.getStatus());
        Map<Long, Share> shares = e.morePointsFirst() ? Map.of() : sharesFor(e, all, points);
        if (allocated) {
            for (EventApplication a : all) {
                if (a.getResponse() != ApplicationResponse.ACCEPTED) continue;
                String outcome = switch (a.getStatus()) { case SELECTED -> "SEAT"; case WAITLISTED -> "WAITING"; default -> "OUT"; };
                rows.add(row(a, profileOf, points, shares, outcome, viewer));
            }
            Map<String, Integer> order = Map.of("SEAT", 0, "WAITING", 1, "OUT", 2);
            rows.sort(Comparator.comparing((Map<String, Object> r) -> order.get((String) r.get("outcome")))
                    .thenComparing(r -> r.get("rank") == null ? Integer.MAX_VALUE : (Integer) r.get("rank")));
        } else {
            Map<Long, EventApplication> byId = new LinkedHashMap<>();
            Map<Long, SeatTime> busy = busyAt(e);
            for (EventApplication a : all) {
                if (a.getResponse() != ApplicationResponse.ACCEPTED) continue;
                StudentProfile p = profileOf.get(a.getStudent().getId());
                if (p == null || p.getStatus() != ProfileStatus.VERIFIED || busy.containsKey(a.getStudent().getId())) continue;
                byId.put(a.getId(), a);
            }
            for (var r : rank(e, byId, points, shares, e.getCapacity(), Instant.now())) {
                Map<String, Object> m = row(byId.get(r.id()), profileOf, points, shares,
                        switch (r.outcome()) { case SELECTED -> "SEAT"; case WAITLISTED -> "WAITING"; default -> "OUT"; }, viewer);
                rows.add(m);
            }
        }
        for (int i = 0; i < rows.size(); i++) rows.get(i).put("position", i + 1);
        return rows;
    }
    private Map<String, Object> row(EventApplication a, Map<Long, StudentProfile> profileOf, Map<Long, Integer> points, Map<Long, Share> shares, String outcome, User viewer) {
        StudentProfile p = profileOf.get(a.getStudent().getId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p == null ? "Student" : p.getName()); m.put("college", p == null ? null : p.getCollege());
        boolean mine = viewer != null && viewer.getId().equals(a.getStudent().getId());
        if (viewer == null || mine) {                       // officials see everything; a student sees only their own points
            m.put("points", points.getOrDefault(a.getStudent().getId(), 0));
            m.put("eagerness", VolunteerPoints.eagerness(a.getEagerness()));
            putShare(m, shares.get(a.getStudent().getId()));
        }
        m.put("outcome", outcome); m.put("rank", a.getPriorityRank()); m.put("auto", a.isAutoJoined());
        m.put("me", viewer != null && viewer.getId().equals(a.getStudent().getId()));
        return m;
    }

    /** The zone in-charge or the office picks who gets seats first for this volunteering. */
    @Transactional
    public Event setPriority(User actor, Long eventId, String mode) {
        Event e = event(eventId);
        String m = mode == null ? "" : mode.trim().toUpperCase();
        if (!m.equals("EQUAL") && !m.equals("MORE_POINTS")) throw err(HttpStatus.BAD_REQUEST, "Choose Equal chance or More points first");
        if (e.getStatus() == EventStatus.ONGOING || e.getStatus() == EventStatus.COMPLETED)
            throw err(HttpStatus.CONFLICT, "Seats are already fixed for this volunteering");
        String before = e.getPriority();
        e.setPriority(m.equals("EQUAL") ? null : m); events.save(e);
        if (!before.equals(e.getPriority())) log(actor.getId(), "SEAT_PRIORITY", e, before, e.getPriority(), null);
        return e;
    }

    /** A student's fair-share account over every other volunteering whose seats were given. */
    public record Share(int asked, double fairShare, int seats, int noShows, int points) {
        public double credits() { return Allocator.credits(fairShare, seats, noShows); }
    }

    /** The accounts of the students who said yes to this volunteering. */
    public Map<Long, Share> sharesFor(Event current, Collection<EventApplication> apps) { return sharesFor(current, apps, pointsByStudent()); }
    private Map<Long, Share> sharesFor(Event current, Collection<EventApplication> apps, Map<Long, Integer> points) {
        return sharesOf(current, apps.stream().filter(a -> a.getResponse() == ApplicationResponse.ACCEPTED).map(a -> a.getStudent().getId()).toList(), points);
    }
    /** The accounts of these students, whether they said yes here or not. */
    public Map<Long, Share> sharesOf(Event current, Collection<Long> students, Map<Long, Integer> points) {
        Map<Long, List<EventApplicationRepository.SeatHistory>> byEvent = new HashMap<>();
        for (var h : applications.seatHistory(current.getId(), SEATS_GIVEN)) {
            boolean drawn = h.rank() != null && (h.status() == ApplicationStatus.WAITLISTED || h.status() == ApplicationStatus.NOT_SELECTED);
            if (hadSeat(h) || drawn) byEvent.computeIfAbsent(h.eventId(), k -> new ArrayList<>()).add(h);   // gave the seat back in time: counts for nothing
        }
        Map<Long, Integer> asked = new HashMap<>(), seats = new HashMap<>();
        Map<Long, Double> earned = new HashMap<>();
        for (var list : byEvent.values()) {
            double[] part = null;                                    // only for lines from before credits were written down
            for (int i = 0; i < list.size(); i++) {
                var h = list.get(i);
                if (h.earned() == null && part == null)
                    part = Allocator.earned(list.stream().mapToDouble(x -> Allocator.speed(points.getOrDefault(x.studentId(), 0))).toArray(),
                            (int) list.stream().filter(x -> x.status() == ApplicationStatus.SELECTED).count());
                asked.merge(h.studentId(), 1, Integer::sum);
                earned.merge(h.studentId(), h.earned() == null ? part[i] : h.earned(), Double::sum);
                if (hadSeat(h)) seats.merge(h.studentId(), 1, Integer::sum);
            }
        }
        Instant windowStart = Instant.now().minus(NO_SHOW_WINDOW_DAYS, ChronoUnit.DAYS);
        Map<Long, Share> out = new HashMap<>(); Map<Long, Integer> missed = new HashMap<>();
        for (var x : attendance.perStudent(AttendanceStatus.ABSENT, windowStart)) missed.put(x.id(), x.n().intValue());
        for (Long id : students) {
            int noShows = missed.getOrDefault(id, 0);
            out.put(id, new Share(asked.getOrDefault(id, 0), earned.getOrDefault(id, 0.0), seats.getOrDefault(id, 0), noShows, points.getOrDefault(id, 0)));
        }
        return out;
    }
    private static boolean hadSeat(EventApplicationRepository.SeatHistory h) { return h.status() == ApplicationStatus.SELECTED || Boolean.TRUE.equals(h.lateDrop()); }

    private static final Set<EventStatus> SEATS_GIVEN = EnumSet.of(EventStatus.ALLOCATED, EventStatus.ONGOING, EventStatus.COMPLETED);
    /** Does this answer count in the student's credits? Someone who gave the seat back in time is left out. */
    private static boolean counts(EventApplication a) {
        return a.getStatus() == ApplicationStatus.SELECTED || a.isLateDrop()
                || (a.getPriorityRank() != null && (a.getStatus() == ApplicationStatus.WAITLISTED || a.getStatus() == ApplicationStatus.NOT_SELECTED));
    }
    /** The part of a seat each of these students earns at this volunteering, with the points they have today. */
    private static double[] parts(List<EventApplication> list, Map<Long, Integer> points) {
        int given = (int) list.stream().filter(a -> a.getStatus() == ApplicationStatus.SELECTED).count();
        return Allocator.earned(list.stream().mapToDouble(a -> Allocator.speed(points.getOrDefault(a.getStudent().getId(), 0))).toArray(), given);
    }
    /**
     * Writes down what each student earned at the moment the seats are given. From then on it stays as it is: points
     * added later, or another student leaving, never change credits that were already earned.
     */
    private void bookCredits(List<EventApplication> all, Map<Long, Integer> points, java.util.function.Predicate<EventApplication> which) {
        List<EventApplication> list = all.stream().filter(AllocationService::counts).toList();
        double[] part = parts(list, points);
        for (int i = 0; i < part.length; i++) if (which.test(list.get(i))) { list.get(i).setCreditEarned(part[i]); applications.save(list.get(i)); }
    }
    /** Volunteering from before credits were written down: write them down once, as they stand today. */
    @org.springframework.context.event.EventListener(org.springframework.boot.context.event.ApplicationReadyEvent.class)
    @Transactional
    public int bookOldCredits() {
        Map<Long, Event> open = new LinkedHashMap<>();
        for (EventApplication a : applications.findByCreditEarnedIsNullAndEvent_StatusIn(SEATS_GIVEN)) if (counts(a)) open.put(a.getEvent().getId(), a.getEvent());
        Map<Long, Integer> points = open.isEmpty() ? Map.of() : pointsByStudent();
        for (Event e : open.values()) bookCredits(applications.findByEvent(e), points, a -> a.getCreditEarned() == null);
        return open.size();
    }

    static void putShare(Map<String, Object> m, Share s) {
        if (s == null) return;
        m.put("credits", Math.round(s.credits() * 100) / 100.0); m.put("fairShare", Math.round(s.fairShare() * 100) / 100.0);
        m.put("asked", s.asked()); m.put("seatsHad", s.seats()); m.put("noShows", s.noShows());
        m.put("speed", Math.round(Allocator.speed(s.points()) * 10) / 10.0); m.put("points", s.points());
    }

    /** Orders the applicants: fair-share credits (Equal chance), or experienced students first (More points first). */
    private List<Allocator.Result> rank(Event e, Map<Long, EventApplication> pool, Map<Long, Integer> points, Map<Long, Share> known, int slots, Instant now) {
        Instant windowStart = now.minus(NO_SHOW_WINDOW_DAYS, ChronoUnit.DAYS);
        if (e.morePointsFirst()) {
            List<Candidate> cs = new ArrayList<>();
            for (EventApplication a : pool.values()) {
                User s = a.getStudent();
                Instant last = attendance.findFirstByStudentAndStatusInOrderByMarkedAtDesc(s, List.of(AttendanceStatus.PRESENT, AttendanceStatus.LATE)).map(Attendance::getMarkedAt).orElse(null);
                cs.add(new Candidate(a.getId(), points.getOrDefault(s.getId(), 0), penalty(s, windowStart), last, a.getAppliedAt(), a.getEagerness() == null ? 1 : a.getEagerness().ordinal()));
            }
            return Allocator.allocate(cs, slots, e.getBuffer(), config, now, new Random(e.getId()), true);
        }
        Map<Long, Share> shares = known != null ? known : sharesFor(e, pool.values(), points);
        List<Allocator.FairCandidate> cs = new ArrayList<>();
        for (EventApplication a : pool.values()) cs.add(new Allocator.FairCandidate(a.getId(), a.getStudent().getId(), shares.get(a.getStudent().getId()).credits(), points.getOrDefault(a.getStudent().getId(), 0)));
        return Allocator.fairShare(cs, slots, e.getBuffer(), e.getId());
    }

    @Transactional
    public Map<String, Object> run(User actor, Long eventId) {
        return runInternal(event(eventId), actor.getId());
    }

    /** At the closing time the seats are given by themselves, also when somebody closed the applications earlier and forgot the rest. */
    @Scheduled(fixedDelayString = "${maatram.deadline-scan-ms:30000}")
    @Transactional
    public void closeExpiredAndAllocate() {
        for (Event e : events.findByStatusAndApplyDeadlineLessThanEqual(EventStatus.PUBLISHED, Instant.now()))
            runInternal(e, null);
        for (Event e : events.findByStatusAndApplyDeadlineLessThanEqual(EventStatus.APPLICATIONS_CLOSED, Instant.now()))
            if (e.getStartAt().isAfter(Instant.now()) && applications.countByEventAndResponse(e, ApplicationResponse.ACCEPTED) > 0) runInternal(e, null);      // nobody is waiting for an answer: it stays closed
    }

    private Map<String, Object> runInternal(Event e, Long actorId) {
        final boolean wasAllocated = e.getStatus() == EventStatus.ALLOCATED;
        int changes = 0;
        if (e.getStatus() == EventStatus.PUBLISHED) {
            e.setStatus(EventStatus.APPLICATIONS_CLOSED);
            events.save(e);
            log(actorId, actorId == null ? "APPLICATIONS_CLOSED_AUTO" : "APPLICATIONS_CLOSED", e, "PUBLISHED", "APPLICATIONS_CLOSED", null);
        }
        if (e.getStatus() != EventStatus.APPLICATIONS_CLOSED && e.getStatus() != EventStatus.ALLOCATED)
            throw err(HttpStatus.CONFLICT, "Seats cannot be given while the volunteering is " + e.getStatus());

        List<EventApplication> all = applications.findByEvent(e);
        // Manual entries are never overwritten; manual SELECTED consume capacity.
        long manualSelected = all.stream().filter(a -> a.getSource() == ApplicationSource.MANUAL
                && a.getStatus() == ApplicationStatus.SELECTED).count();
        Map<Long, EventApplication> pool = new LinkedHashMap<>();
        Instant now = Instant.now();
        int ineligible = 0, kept = 0;
        Map<Long, Integer> points = pointsByStudent();
        Map<Long, SeatTime> busy = busyAt(e);
        Set<Long> checked = new HashSet<>();                         // students whose anchor has verified them
        for (StudentProfile p : profiles.findByUserIn(all.stream().map(EventApplication::getStudent).toList())) if (p.getStatus() == ProfileStatus.VERIFIED) checked.add(p.getUser().getId());
        for (EventApplication a : all) {
            if (a.getSource() != ApplicationSource.ALGORITHM || a.getResponse() != ApplicationResponse.ACCEPTED) continue;
            if (!EnumSet.of(ApplicationStatus.APPLIED, ApplicationStatus.SELECTED, ApplicationStatus.WAITLISTED,
                    ApplicationStatus.NOT_SELECTED).contains(a.getStatus())) continue;
            if (!checked.contains(a.getStudent().getId())) { // only verified students are eligible
                if (setStatus(a, ApplicationStatus.NOT_SELECTED, null, e, null)) changes++;
                ineligible++;
                continue;
            }
            // a student who said "I'm coming" keeps the seat, whatever changes later
            if (wasAllocated && a.getStatus() == ApplicationStatus.SELECTED && a.getConfirmedAt() != null) { kept++; continue; }
            SeatTime other = busy.get(a.getStudent().getId());
            if (other != null) { // nobody gets two seats at the same time
                if (setStatus(a, ApplicationStatus.NOT_SELECTED, null, e, "You have a seat at " + other.title() + " at that time, so your yes for " + e.getTitle() + " was left out. It does not touch your credits.")) changes++;
                ineligible++;
                continue;
            }
            pool.put(a.getId(), a);
        }
        int slots = (int) Math.max(0, e.getCapacity() - manualSelected - kept);

        Map<Long, Share> shares = sharesFor(e, pool.values(), points);
        var results = rank(e, pool, points, shares, slots, now);   // the same applicants always give the same order
        Map<Long, SeatReason.Numbers> numbers = new HashMap<>();
        for (EventApplication a : pool.values()) {
            User s = a.getStudent(); int p = points.getOrDefault(s.getId(), 0); Share share = shares.get(s.getId());
            numbers.put(a.getId(), new SeatReason.Numbers((int) Math.round(share.credits() * 100), p, e.morePointsFirst() ? p - penalty(s, now.minus(NO_SHOW_WINDOW_DAYS, ChronoUnit.DAYS)) : 0,
                    a.getEagerness() == null ? 1 : a.getEagerness().ordinal(), share));
        }
        int sel = 0, wl = 0, ns = 0;
        for (var r : results) {
            EventApplication a = pool.get(r.id());
            a.setWhy(SeatReason.write(results, r.rank(), slots, e.morePointsFirst(), numbers));
            ApplicationStatus st = switch (r.outcome()) {
                case SELECTED -> { sel++; yield ApplicationStatus.SELECTED; }
                case WAITLISTED -> { wl++; yield ApplicationStatus.WAITLISTED; }
                case NOT_SELECTED -> { ns++; yield ApplicationStatus.NOT_SELECTED; }
            };
            if (setStatus(a, st, r.rank(), e, null)) changes++;
        }
        bookCredits(all, points, a -> true);
        e.setStatus(EventStatus.ALLOCATED);
        events.save(e);
        // a re-run that changed nothing is not worth a history entry
        if (!wasAllocated || changes > 0) log(actorId, "ALLOCATION_RUN", e, null,
                "selected=" + (sel + kept) + " waitlisted=" + wl + " notSelected=" + ns + " ineligible=" + ineligible
                        + " manualSelected=" + manualSelected + " slots=" + slots, null);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", e.getStatus()); out.put("selected", sel + kept); out.put("waitlisted", wl);
        out.put("notSelected", ns + ineligible); out.put("manualSelected", manualSelected);
        out.put("changed", changes); out.put("firstRun", !wasAllocated);
        return out;
    }

    /** Applies the status, notifying the student only when the result actually changed. */
    private boolean setStatus(EventApplication a, ApplicationStatus st, Integer rank, Event e, String why) {
        boolean changed = a.getStatus() != st;
        a.setStatus(st); a.setPriorityRank(rank); a.setSource(ApplicationSource.ALGORITHM);
        if (changed && st == ApplicationStatus.SELECTED) startConfirm(a, e, Instant.now());
        applications.save(a);
        if (!changed) return false;
        String msg = why != null ? why : switch (st) {
            case SELECTED -> "You have a seat at " + e.getTitle() + ", " + Ist.when(e.getStartAt()) + "." + confirmNote(a);
            case WAITLISTED -> "You are on the waitlist for " + e.getTitle() + ". We'll tell you as soon as a seat is free.";
            default -> "You were not selected for " + e.getTitle() + " this time.";
        };
        notifyUser(a.getStudent(), "ALLOCATION_" + st, e, msg);
        return true;
    }

    // ---------------- manual override ----------------

    @Transactional
    public EventApplication manualAdd(User actor, Long eventId, Long studentId, String email, String reason) {
        reason = requireReason(reason);
        Event e = event(eventId);
        if (!EnumSet.of(EventStatus.APPLICATIONS_CLOSED, EventStatus.ALLOCATED, EventStatus.ONGOING).contains(e.getStatus()))
            throw err(HttpStatus.CONFLICT, "Manual add is only possible after applications close");
        User student = studentId != null ? users.findById(studentId).orElse(null)
                : email != null ? users.findByEmail(email.trim().toLowerCase()).orElse(null) : null;
        if (student == null || student.getRole() != Role.STUDENT) throw err(HttpStatus.NOT_FOUND, "Student not found");
        boolean verified = profiles.findByUser(student).map(p -> p.getStatus() == ProfileStatus.VERIFIED).orElse(false);
        if (!verified) throw err(HttpStatus.CONFLICT, "Student profile is not verified");

        EventApplication a = applications.findByEventAndStudent(e, student).orElse(null);
        String before = a == null ? null : a.getStatus().name();
        if (a == null) { a = new EventApplication(); a.setEvent(e); a.setStudent(student); }
        else if (a.getStatus() == ApplicationStatus.SELECTED) throw err(HttpStatus.CONFLICT, "Student is already selected");
        elsewhere(student, e).ifPresent(o -> { throw err(HttpStatus.CONFLICT, "This student has a seat at " + o.title() + " at that time"); });
        a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(ApplicationStatus.SELECTED);
        a.setSource(ApplicationSource.MANUAL); a.setPriorityRank(null); a.setWhy(SeatReason.later(null, SeatReason.ADDED));
        startConfirm(a, e, Instant.now());
        a = applications.save(a);
        Long added = a.getId();
        bookCredits(applications.findByEvent(e), pointsByStudent(), x -> x.getId().equals(added));   // the others keep what they earned
        log(actor.getId(), "MANUAL_ADD", e, "student=" + student.getId() + " " + before, "student=" + student.getId() + " SELECTED", reason);
        notifyUser(student, "MANUAL_ADD", e, "You have been added to " + e.getTitle() + "." + confirmNote(a));
        return a;
    }

    @Transactional
    public EventApplication remove(User actor, Long applicationId, String reason) {
        reason = requireReason(reason);
        EventApplication a = applications.findById(applicationId).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Application not found"));
        Event e = a.getEvent();
        if (a.getStatus() == ApplicationStatus.REMOVED) throw err(HttpStatus.CONFLICT, "Already removed");
        if (e.getStatus() == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "This volunteering is finished");
        boolean wasSelected = a.getStatus() == ApplicationStatus.SELECTED;
        String before = a.getStatus().name();
        a.setStatus(ApplicationStatus.REMOVED); a.setSource(ApplicationSource.MANUAL);
        a = applications.save(a);
        log(actor.getId(), "MANUAL_REMOVE", e, "student=" + a.getStudent().getId() + " " + before,
                "student=" + a.getStudent().getId() + " REMOVED", reason);
        notifyUser(a.getStudent(), "REMOVED", e, "You have been removed from " + e.getTitle() + ".");
        if (wasSelected) promoteNext(e, "Spot freed: student " + a.getStudent().getId() + " removed");
        return a;
    }

    // ---------------- decline after allocation + promotion ----------------

    /** Student withdraws after allocation. A freed SELECTED spot is filled from the waitlist. */
    @Transactional
    public void declineAfterAllocation(User student, EventApplication a) {
        Event e = a.getEvent();
        if (e.getStatus() != EventStatus.ALLOCATED) throw err(HttpStatus.CONFLICT, "Applications are closed for this volunteering");
        ApplicationStatus before = a.getStatus();
        if (before != ApplicationStatus.SELECTED && before != ApplicationStatus.WAITLISTED)
            throw err(HttpStatus.CONFLICT, "Your application can no longer be changed");
        a.setResponse(ApplicationResponse.DECLINED); a.setStatus(ApplicationStatus.WITHDRAWN);
        // giving up a seat less than 24 hours before the start counts against the student (see penalty())
        if (before == ApplicationStatus.SELECTED && !e.practice() && Instant.now().isAfter(e.getStartAt().minus(24, ChronoUnit.HOURS))) a.setLateDrop(true);
        applications.save(a);
        settled(student, e);
        log(student.getId(), "STUDENT_DECLINED", e, "student=" + student.getId() + " " + before,
                "student=" + student.getId() + " WITHDRAWN", "Declined by student");
        if (before == ApplicationStatus.SELECTED) promoteNext(e, "Spot freed: student " + student.getId() + " declined");
    }

    // ---------------- seats nobody has ----------------

    /** Seats move on until two hours before the start: later nobody could still plan to come. */
    public static final java.time.Duration MOVE_UNTIL = java.time.Duration.ofHours(2);
    public static boolean seatsStillMove(Event e) { return e.getStatus() == EventStatus.ALLOCATED && e.getStartAt().isAfter(Instant.now().plus(MOVE_UNTIL)); }
    /** Seats nobody has after the seats were given. */
    public int openSeats(Event e) {
        return seatsStillMove(e) ? (int) Math.max(0, e.getCapacity() - applications.countByEventAndStatus(e, ApplicationStatus.SELECTED)) : 0;
    }

    /**
     * A free seat goes to the next student who said yes: the waitlist first, then those who missed out, always in the
     * order the seats were given. Somebody with another seat at that time is passed over.
     */
    public Optional<EventApplication> promoteNext(Event e, String why) {
        if (openSeats(e) < 1) return Optional.empty();
        Map<Long, SeatTime> busy = busyAt(e);
        var next = applications.findByEvent(e).stream()
                .filter(a -> a.getResponse() == ApplicationResponse.ACCEPTED && !busy.containsKey(a.getStudent().getId()))
                .filter(a -> a.getStatus() == ApplicationStatus.WAITLISTED || (a.getStatus() == ApplicationStatus.NOT_SELECTED && a.getPriorityRank() != null))
                .min(Comparator.comparing((EventApplication a) -> a.getStatus() == ApplicationStatus.WAITLISTED ? 0 : 1)
                        .thenComparing(EventApplication::getPriorityRank, Comparator.nullsLast(Comparator.naturalOrder())));
        next.ifPresent(a -> {
            String before = a.getStatus().name();
            a.setStatus(ApplicationStatus.SELECTED); a.setWhy(SeatReason.later(a.getWhy(), SeatReason.MOVED));
            startConfirm(a, e, Instant.now());
            applications.save(a);
            log(null, "WAITLIST_PROMOTED", e, "student=" + a.getStudent().getId() + " " + before,
                    "student=" + a.getStudent().getId() + " SELECTED", why);
            notifyUser(a.getStudent(), "PROMOTED", e, "A seat is free: you now have a seat at " + e.getTitle() + ", " + Ist.when(e.getStartAt()) + "." + confirmNote(a));
        });
        return next;
    }

    /** Nobody is waiting and a seat is free: the first student who says yes has it. */
    @Transactional
    public EventApplication takeOpenSeat(User student, Long eventId) {
        Event e = events.hold(eventId).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more"));
        EventApplication a = applications.findByEventAndStudent(e, student).orElse(null);
        if (a != null && a.getStatus() == ApplicationStatus.SELECTED) return a;
        if (a != null && a.getStatus() == ApplicationStatus.REMOVED) throw err(HttpStatus.CONFLICT, "Ask your zone in-charge if you want to come after all");
        while (openSeats(e) > 0 && promoteNext(e, "Seat was free").isPresent()) { }       // whoever waited goes first
        if (a != null && a.getStatus() == ApplicationStatus.SELECTED) return a;
        if (openSeats(e) < 1) throw err(HttpStatus.CONFLICT, "Somebody was faster: all seats are taken now. Thank you for being ready to come!");
        if (a == null) { a = new EventApplication(); a.setEvent(e); a.setStudent(student); }
        a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(ApplicationStatus.SELECTED); a.setSource(ApplicationSource.ALGORITHM);
        a.setWhy(SeatReason.later(null, SeatReason.FIRST)); a.setPriorityRank(null); a.setLateDrop(false); a.setAutoJoined(false); a.setReleasedAt(null);
        a.setConfirmBy(null); a.setConfirmedAt(Instant.now()); a.setRemindedAt(null); a.setDayBeforeAt(null);
        a = applications.save(a);
        Long taken = a.getId();
        bookCredits(applications.findByEvent(e), pointsByStudent(), x -> x.getId().equals(taken));       // the others keep what they earned
        settled(student, e);
        log(student.getId(), "OPEN_SEAT_TAKEN", e, null, "student=" + student.getId() + " SELECTED", "First to say yes");
        return a;
    }

    /** How many seats each student has had, to ask those with the fewest first. */
    public Map<Long, Integer> seatsHad(Event except) {
        Map<Long, Integer> m = new HashMap<>();
        for (var h : applications.seatHistory(except.getId(), SEATS_GIVEN)) if (hadSeat(h)) m.merge(h.studentId(), 1, Integer::sum);
        return m;
    }

    // ---------------- audit view ----------------

    public List<AuditLog> auditFor(Long eventId) {
        return audit.findByEntityAndEntityIdOrderByIdDesc("event", event(eventId).getId());
    }
}
