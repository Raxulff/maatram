package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;

/**
 * "Join automatically": a student who switched it on is entered into every open event that falls on days they
 * ticked as free and within their travel range. They can still decline. Runs when an event is published and when
 * the student changes their days, travel range or the switch.
 */
@Service
public class AutoJoinService {
    private static final Logger log = LoggerFactory.getLogger(AutoJoinService.class);
    private final AvailabilityRepository availability;
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final StudentProfileRepository profiles;
    private final CollegeIndex collegeIndex;
    private final EventService eventService;
    private final NotificationRepository notifications;

    public AutoJoinService(AvailabilityRepository availability, EventRepository events, EventApplicationRepository applications,
                           StudentProfileRepository profiles, CollegeIndex collegeIndex, @Lazy EventService eventService,
                           NotificationRepository notifications) {
        this.availability = availability; this.events = events; this.applications = applications; this.profiles = profiles;
        this.collegeIndex = collegeIndex; this.eventService = eventService; this.notifications = notifications;
    }

    /** Would this student (with these settings) be joined to this event automatically? */
    private boolean fits(Availability a, StudentProfile p, Event e) {
        if (a == null || !Boolean.TRUE.equals(a.getAutoJoin()) || a.getTravelKm() == null) return false;
        if (p == null || p.getStatus() != ProfileStatus.VERIFIED) return false;
        if (e.getStatus() != EventStatus.PUBLISHED || !e.getApplyDeadline().isAfter(Instant.now())) return false;
        if (!EventZones.forZone(e.getZone(), collegeIndex.zoneOf(p.getCollege()))) return false;
        if (!"FREE".equals(AvailabilityService.fit(a, AvailabilityService.days(e.getStartAt(), e.getEndAt())))) return false;
        var reach = AvailabilityService.reach(a, CollegePlaces.of(p.getCollege()), e);
        return reach == null || !reach.tooFar();
    }

    private boolean join(User s, Event e, Availability a) {
        if (applications.findByEventAndStudent(e, s).isPresent()) return false;    // never overrides the student's own answer
        try {
            eventService.respond(s, e.getId(), ApplicationResponse.ACCEPTED, a.getAutoEagerness() == null ? Eagerness.MEDIUM : a.getAutoEagerness());
            applications.findByEventAndStudent(e, s).ifPresent(app -> { app.setAutoJoined(true); applications.save(app); });
            notifications.save(new Notification(s.getId(), "AUTO_JOINED", e.getId(),
                    "You were joined automatically to " + e.getTitle() + ": it is on a day you are free and within your travel range. Decline it if you cannot go."));
            return true;
        } catch (Exception ex) { log.debug("auto-join skipped for {} / {}: {}", s.getEmail(), e.getTitle(), ex.getMessage()); return false; }
    }

    /** After a student changes their days, range or switch: join every open event that now fits. */
    public int forStudent(User s) {
        Availability a = availability.findByUser(s).orElse(null);
        StudentProfile p = profiles.findByUser(s).orElse(null);
        int n = 0;
        for (Event e : events.findByStatusOrderByStartAtAsc(EventStatus.PUBLISHED)) if (fits(a, p, e) && join(s, e, a)) n++;
        return n;
    }

    /** After an event is published: join every student with the switch on for whom it fits. */
    public int forEvent(Event e) {
        Map<Long, StudentProfile> byUser = new HashMap<>();
        for (StudentProfile p : profiles.findByStatus(ProfileStatus.VERIFIED)) byUser.put(p.getUser().getId(), p);
        int n = 0;
        for (Availability a : availability.findAll()) {
            StudentProfile p = byUser.get(a.getUser().getId());
            if (fits(a, p, e) && join(a.getUser(), e, a)) n++;
        }
        if (n > 0) log.info("Auto-joined {} students to {}", n, e.getTitle());
        return n;
    }
}
