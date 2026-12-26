package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * "Say yes for me": the app says yes to every volunteering on a free day within the travel range, and tells the
 * student. When the plan changes, a yes the app gave is taken back too; the student's own answers are never touched.
 * It is on for one week. The student hears about it a day before it turns off, and one tap keeps it on for one more week.
 */
@Service
public class AutoJoinService {
    private static final Logger log = LoggerFactory.getLogger(AutoJoinService.class);
    private final AvailabilityService availability;
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final StudentProfileRepository profiles;
    private final CollegeIndex collegeIndex;
    private final EventService eventService;
    private final NotificationRepository notifications;

    public AutoJoinService(AvailabilityService availability, EventRepository events, EventApplicationRepository applications,
                           StudentProfileRepository profiles, CollegeIndex collegeIndex, @Lazy EventService eventService,
                           NotificationRepository notifications) {
        this.availability = availability; this.events = events; this.applications = applications; this.profiles = profiles;
        this.collegeIndex = collegeIndex; this.eventService = eventService; this.notifications = notifications;
    }

    private static boolean open(Event e) { return e.getStatus() == EventStatus.PUBLISHED && e.getApplyDeadline().isAfter(Instant.now()); }
    private static boolean wants(Availability a) { return a != null && a.autoOn(AvailabilityService.today()) && a.getTravelKm() != null; }

    /** The message a day before it turns off, and the one when it is off without that message (the server was asleep). Both open the planner. */
    public static final String ENDS = "AUTO_ENDS", OFF = "AUTO_OFF";
    @org.springframework.beans.factory.annotation.Autowired private AvailabilityRepository plans;
    /**
     * Looks after the weeks. Whoever had it on before there were weeks starts one now. mayTell: nobody is told at night.
     * Returns how many were told or switched off.
     */
    @Transactional
    public int weeks(LocalDate today, boolean mayTell) {
        int n = 0;
        for (Availability a : plans.findByAutoJoinTrue()) {
            LocalDate until = a.getAutoUntil();
            if (until == null) a.setAutoUntil(today.plusDays(AvailabilityService.AUTO_DAYS));
            else if (until.isBefore(today)) {
                if (a.getAutoToldAt() == null) { if (!mayTell) continue; tell(a, OFF, "\u201cSay yes for me\u201d is off now, because its week is over. Do you want one more week?"); }
                a.setAutoJoin(false); a.setAutoUntil(null); a.setAutoToldAt(null); n++;
            } else if (mayTell && a.getAutoToldAt() == null && !until.isAfter(today.plusDays(1))) {
                tell(a, ENDS, "\u201cSay yes for me\u201d turns off " + (until.isAfter(today) ? "tomorrow night" : "tonight") + ". Do you want one more week?");
                a.setAutoToldAt(Instant.now()); n++;
            } else continue;
            plans.save(a);
        }
        return n;
    }
    /** The student has answered: the question about one more week does not pop up again. */
    @Transactional
    public void answered(User s) {
        for (Notification n : notifications.findByUserIdAndReadAtIsNull(s.getId())) if (ENDS.equals(n.getType()) || OFF.equals(n.getType())) { n.setReadAt(Instant.now()); notifications.save(n); }
    }
    private void tell(Availability a, String type, String text) { notifications.save(new Notification(a.getUser().getId(), type, null, text)); }

    private boolean join(User s, Event e, Eagerness eagerness, AvailabilityService.Reach reach) {
        if (applications.findByEventAndStudent(e, s).isPresent()) return false;    // never overrides the student's own answer
        try {
            eventService.respond(s, e.getId(), ApplicationResponse.ACCEPTED, eagerness == null ? Eagerness.MEDIUM : eagerness);
            applications.findByEventAndStudent(e, s).ifPresent(app -> { app.setAutoJoined(true); applications.save(app); });
            notifications.save(new Notification(s.getId(), "AUTO_JOINED", e.getId(),
                    "We said yes to " + e.getTitle() + " for you: " + AvailabilityService.whenAndWhere(e, reach) + ". You are free that day. Can't go? Open it and say no."));
            return true;
        } catch (Exception ex) { log.debug("auto-join skipped for {} / {}: {}", s.getEmail(), e.getTitle(), ex.getMessage()); return false; }
    }

    /** What changed by itself after a student changed their plan. */
    public record Change(List<String> joined, List<String> takenBack) {}

    /** After a student changes their days, range or switch. */
    public Change forStudent(User s) {
        var plan = availability.planOf(s);
        List<String> joined = new ArrayList<>(), back = new ArrayList<>();
        for (EventApplication app : applications.findByStudent(s)) {
            Event e = app.getEvent();
            boolean ours = app.isAutoJoined() && app.getEditCount() == 0 && app.getStatus() == ApplicationStatus.APPLIED;
            if (!ours || !open(e) || suits(plan, e)) continue;
            applications.delete(app);                                     // as if it was never said, so the day can be ticked again
            back.add(e.getTitle());
        }
        StudentProfile p = profiles.findByUser(s).orElse(null);
        if (!wants(plan.days()) || p == null || p.getStatus() != ProfileStatus.VERIFIED) return new Change(joined, back);
        String zone = collegeIndex.zoneOf(p.getCollege());
        for (Event e : events.findByStatusOrderByStartAtAsc(EventStatus.PUBLISHED))
            if (open(e) && EventZones.forZone(e.getZone(), zone) && suits(plan, e)
                    && join(s, e, plan.days().getAutoEagerness(), AvailabilityService.reach(plan.days(), plan.college(), e))) joined.add(e.getTitle());
        return new Change(joined, back);
    }
    private static boolean suits(AvailabilityService.Plan plan, Event e) {
        if (!"FREE".equals(AvailabilityService.fit(plan.days(), AvailabilityService.days(e.getStartAt(), e.getEndAt())))) return false;
        var reach = AvailabilityService.reach(plan.days(), plan.college(), e);
        return (reach == null || !reach.tooFar()) && SeatClash.among(plan.seats(), e).isEmpty();
    }

    /** After a volunteering is announced: says yes for every student who wants that and whom it suits. Returns who. */
    public Set<Long> forEvent(Event e) {
        Set<Long> done = new HashSet<>();
        if (!open(e)) return done;
        var all = availability.people();
        for (var m : availability.matches(e, all)) {
            Availability a = all.plan().get(m.user().getId());
            if (wants(a) && m.suits() && join(m.user(), e, a.getAutoEagerness(), m.reach())) done.add(m.user().getId());
        }
        if (!done.isEmpty()) log.info("Said yes for {} students to {}", done.size(), e.getTitle());
        return done;
    }
}
