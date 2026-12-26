package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.service.AvailabilityService.Match;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Uses the free days of the students so that no seat stays empty.
 * Before the closing time: too few said yes, so students who are free that day and have not answered are asked, once.
 * After the seats are given: a free seat goes to whoever is waiting; when nobody is, it is offered to students who are
 * free that day, first those with the lowest count (see TurnService), and the first yes has it.
 */
@Service
public class SeatFiller {
    public static final String STILL_FREE = "STILL_FREE", OPEN_SEAT = "OPEN_SEAT";
    /** The next students are asked after this time if the seat is still free. */
    public static final Duration NEXT_ROUND = Duration.ofHours(2);
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final NotificationRepository notifications;
    private final AvailabilityService availability;
    private final AllocationService allocation;
    private final TurnService turns;

    public SeatFiller(EventRepository events, EventApplicationRepository applications, NotificationRepository notifications,
                      AvailabilityService availability, AllocationService allocation, TurnService turns) {
        this.events = events; this.applications = applications; this.notifications = notifications;
        this.availability = availability; this.allocation = allocation; this.turns = turns;
    }

    private long yes(Event e) { return applications.countByEventAndResponse(e, ApplicationResponse.ACCEPTED); }
    /** Students this volunteering suits who have not answered yet. */
    private List<Match> unanswered(Event e, AvailabilityService.People all) {
        Set<Long> answered = new HashSet<>();
        for (EventApplication a : applications.findByEvent(e)) answered.add(a.getStudent().getId());
        return availability.matches(e, all).stream().filter(m -> m.suits() && !answered.contains(m.user().getId())).toList();
    }
    private Set<Long> told(Event e, String type) {
        Set<Long> s = new HashSet<>();
        for (Notification n : notifications.findByEventIdAndType(e.getId(), type)) s.add(n.getUserId());
        return s;
    }

    /** Before the closing time. gently = leave out students who heard about it only a few hours ago. Returns how many were asked. */
    @Transactional
    public int askFree(Event e, boolean gently) {
        if (e.getStatus() != EventStatus.PUBLISHED || !e.getApplyDeadline().isAfter(Instant.now())) return 0;
        Set<Long> skip = told(e, STILL_FREE);
        if (gently) for (Notification n : notifications.findByEventIdAndType(e.getId(), "EVENT_PUBLISHED"))
            if (n.getCreatedAt().isAfter(Instant.now().minus(Duration.ofHours(3)))) skip.add(n.getUserId());
        long need = e.getCapacity() - yes(e);
        int n = 0;
        for (Match m : unanswered(e, availability.people())) {
            if (skip.contains(m.user().getId())) continue;
            notifications.save(new Notification(m.user().getId(), STILL_FREE, e.getId(), e.getTitle()
                    + (need > 0 ? " still needs " + need + (need == 1 ? " student: " : " students: ") : " is still open: ")
                    + AvailabilityService.whenAndWhere(e, m.reach()) + ". You are free that day. Can you come?"));
            n++;
        }
        return n;
    }

    /** After the seats are given. all = ask everybody it suits at once. Returns how many got the seat or were asked. */
    @Transactional
    public int fill(Long eventId, boolean mayAsk, boolean all) {
        Event e = events.findById(eventId).orElse(null);
        if (e == null) return 0;
        int n = 0;
        while (allocation.promoteNext(e, "Seat was free").isPresent()) n++;
        int open = allocation.openSeats(e);
        return open == 0 || !mayAsk ? n : n + offer(e, open, all);
    }
    private int offer(Event e, int open, boolean all) {
        Instant now = Instant.now();
        boolean everybody = all || e.homeVisit() || e.getStartAt().isBefore(now.plus(Duration.ofHours(24)));        // a home visit does not wait for a second round
        List<Notification> before = notifications.findByEventIdAndType(e.getId(), OPEN_SEAT);
        if (!everybody && before.stream().anyMatch(n -> n.getCreatedAt().isAfter(now.minus(NEXT_ROUND)))) return 0;
        Set<Long> told = new HashSet<>();
        for (Notification n : before) told.add(n.getUserId());
        Map<Long, Integer> had = turns.counts(e);
        List<Match> who = unanswered(e, availability.people()).stream().filter(m -> !told.contains(m.user().getId()))
                .sorted(Comparator.comparing((Match m) -> had.getOrDefault(m.user().getId(), 0)).thenComparing(m -> m.reach() == null ? 1e6 : m.reach().distanceKm()))
                .limit(everybody ? Long.MAX_VALUE : Math.max(5, 3L * open)).toList();
        for (Match m : who)
            notifications.save(new Notification(m.user().getId(), OPEN_SEAT, e.getId(), (open == 1 ? "1 seat is" : open + " seats are") + " free at " + e.getTitle() + ": "
                    + AvailabilityService.whenAndWhere(e, m.reach()) + ". You are free that day. The first to say yes has it."));
        return who.size();
    }

    /** For the in-charge: how many said yes, how many more students are free that day, and how many of them were asked. */
    @Transactional(readOnly = true)
    public Map<Long, Map<String, Object>> overview(Collection<Event> list) {
        Map<Long, Map<String, Object>> out = new LinkedHashMap<>();
        AvailabilityService.People all = null;
        for (Event e : list) {
            boolean open = e.getStatus() == EventStatus.PUBLISHED && e.getApplyDeadline().isAfter(Instant.now());
            int seats = allocation.openSeats(e);
            if (!open && seats == 0) continue;
            if (all == null) all = availability.people();
            Set<Long> told = told(e, open ? STILL_FREE : OPEN_SEAT);
            List<Match> who = unanswered(e, all);
            out.put(e.getId(), Map.of("yes", yes(e), "free", who.size(), "asked", who.stream().filter(m -> told.contains(m.user().getId())).count(), "openSeats", seats));
        }
        return out;
    }
}
