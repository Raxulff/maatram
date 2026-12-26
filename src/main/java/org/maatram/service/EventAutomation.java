package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/**
 * The jobs that keep events moving without anyone pressing buttons:
 *  - seats: remind students to confirm, give unconfirmed seats to the waitlist, send the day-before reminder;
 *  - empty seats: ask students who are free that day, by day only (see SeatFiller);
 *  - event day: open attendance an hour before the start, complete the event 3 hours after the end;
 *  - weekly: nudge verified students who have no free day in the next two weeks;
 *  - "Say yes for me": tell the student a day before it turns off, and turn it off after its week.
 * Switch off with maatram.automation.enabled=false (the tests call the methods directly).
 */
@Service
public class EventAutomation {
    private static final Logger log = LoggerFactory.getLogger(EventAutomation.class);
    public static final Duration REMIND_BEFORE = Duration.ofHours(6);
    public static final Duration OPEN_BEFORE = Duration.ofMinutes(60);
    public static final Duration COMPLETE_AFTER = Duration.ofHours(3);

    private final boolean enabled;
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final AllocationService allocation;
    private final AttendanceService attendance;
    private final NotificationRepository notifications;
    private final StudentProfileRepository profiles;
    private final AvailabilityRepository availability;
    private final SeatFiller filler;

    public EventAutomation(@Value("${maatram.automation.enabled:true}") boolean enabled, EventRepository events,
                           EventApplicationRepository applications, AllocationService allocation, AttendanceService attendance,
                           NotificationRepository notifications, StudentProfileRepository profiles, AvailabilityRepository availability, SeatFiller filler) {
        this.enabled = enabled; this.events = events; this.applications = applications; this.allocation = allocation;
        this.attendance = attendance; this.notifications = notifications; this.profiles = profiles; this.availability = availability; this.filler = filler;
    }

    @Scheduled(fixedDelayString = "${maatram.automation-scan-ms:60000}", initialDelayString = "${maatram.automation-initial-ms:30000}")
    public void everyMinute() {
        if (!enabled) return;
        run("release", this::releaseUnconfirmed);
        run("fill", this::fillSeats);
        run("remind", this::remindToConfirm);
        run("day-before", this::dayBefore);
        run("open", this::autoOpen);
        run("complete", this::autoComplete);
    }

    @Scheduled(fixedDelayString = "${maatram.nudge-scan-ms:3600000}", initialDelayString = "${maatram.nudge-initial-ms:120000}")
    public void hourly() {
        if (!enabled) return;
        run("practice", practice::clearOld);
        if (daytime()) run("ask", this::askFree);
        run("nudge", this::nudgeFreeDays);
        run("yes-weeks", () -> autoJoin.weeks(Ist.today(), daytime()));
    }

    @org.springframework.beans.factory.annotation.Autowired private AutoJoinService autoJoin;
    @org.springframework.beans.factory.annotation.Autowired private PracticeService practice;
    private interface Job { int run(); }
    private void run(String name, Job job) {
        try { int n = job.run(); if (n > 0) log.info("Automation {}: {}", name, n); }
        catch (Exception ex) { log.warn("Automation {} failed: {}", name, ex.getMessage()); }
    }

    // ---------- seats ----------

    /** Selected, not confirmed, deadline passed: the seat goes to the next student on the waitlist. */
    public int releaseUnconfirmed() {
        Instant now = Instant.now();
        int n = 0;
        for (EventApplication a : applications.findByStatusAndConfirmedAtIsNullAndConfirmByIsNotNull(ApplicationStatus.SELECTED)) {
            if (a.getConfirmBy().isAfter(now)) continue;
            if (a.getEvent().getStatus() != EventStatus.ALLOCATED) continue;
            try { allocation.releaseUnconfirmed(a); n++; }
            catch (Exception ex) { log.warn("Could not release seat {}: {}", a.getId(), ex.getMessage()); }
        }
        return n;
    }

    /** Nobody is asked for a seat at night. */
    private static boolean daytime() { int h = java.time.ZonedDateTime.now(Ist.ZONE).getHour(); return h >= 7 && h < 22; }
    private final Map<Long, Instant> lookedAt = new java.util.concurrent.ConcurrentHashMap<>();
    /** Free seats go to whoever is waiting; then, every quarter of an hour, we look for students who are free that day. */
    public int fillSeats() {
        Instant now = Instant.now();
        int n = 0;
        for (Event e : events.findByStatusOrderByStartAtAsc(EventStatus.ALLOCATED)) {
            if (allocation.openSeats(e) == 0) continue;
            boolean ask = daytime() && lookedAt.getOrDefault(e.getId(), Instant.EPOCH).isBefore(now.minus(Duration.ofMinutes(15)));
            if (ask) lookedAt.put(e.getId(), now);
            try { n += filler.fill(e.getId(), ask, false); }
            catch (Exception ex) { log.warn("Could not fill the seats of event {}: {}", e.getId(), ex.getMessage()); }
        }
        return n;
    }

    /** A day before applications close and still too few: students who are free that day and have not answered are asked, once. */
    public int askFree() {
        Instant now = Instant.now();
        int n = 0;
        for (Event e : events.findByStatusOrderByStartAtAsc(EventStatus.PUBLISHED)) {
            if (e.getApplyDeadline().isAfter(now.plus(Duration.ofHours(24)))) continue;
            if (applications.countByEventAndResponse(e, ApplicationResponse.ACCEPTED) >= e.getCapacity()) continue;
            n += filler.askFree(e, true);
        }
        return n;
    }

    /** Not confirmed, less than 6 hours left (half an hour for a home visit): one reminder. */
    public int remindToConfirm() {
        Instant now = Instant.now();
        int n = 0;
        for (EventApplication a : applications.findByStatusAndConfirmedAtIsNullAndConfirmByIsNotNull(ApplicationStatus.SELECTED)) {
            if (a.getRemindedAt() != null || !a.getConfirmBy().isAfter(now) || a.getConfirmBy().isAfter(now.plus(a.getEvent().homeVisit() ? HomeVisitService.ANSWER.dividedBy(2) : REMIND_BEFORE))) continue;
            Event e = a.getEvent();
            notifications.save(new Notification(a.getStudent().getId(), "CONFIRM_REMINDER", e.getId(),
                    "Confirm your seat for " + e.getTitle() + " by " + Ist.when(a.getConfirmBy()) + "."));
            a.setRemindedAt(now); applications.save(a); n++;
        }
        return n;
    }

    /** Confirmed seats of events starting within 24 hours: "Tomorrow/Today: X at venue, time". */
    public int dayBefore() {
        Instant now = Instant.now();
        LocalDate today = Ist.today();
        int n = 0;
        for (Event e : events.findByStatusAndStartAtBetween(EventStatus.ALLOCATED, now, now.plus(Duration.ofHours(24)))) {
            String when = Ist.date(e.getStartAt()).equals(today) ? "Today" : "Tomorrow";
            for (EventApplication a : applications.findByEvent(e)) {
                if (!a.isConfirmed() || a.getDayBeforeAt() != null) continue;
                notifications.save(new Notification(a.getStudent().getId(), "DAY_BEFORE", e.getId(),
                        when + ": " + e.getTitle() + (e.homeVisit() ? "" : " at " + e.getVenue()) + ", " + Ist.time(e.getStartAt())
                                + (e.homeVisit() ? ". The address is in the app, only for you" : "")
                                + ". Tap Can't come if your plans changed, so someone else can go."));
                a.setDayBeforeAt(now); applications.save(a); n++;
            }
        }
        return n;
    }

    // ---------- event day ----------

    /** Allocated events starting within the hour: attendance opens by itself. */
    public int autoOpen() {
        int n = 0;
        for (Event e : events.findByStatusAndStartAtLessThanEqual(EventStatus.ALLOCATED, Instant.now().plus(OPEN_BEFORE))) {
            attendance.openAuto(e); n++;
        }
        return n;
    }

    /** Ongoing events whose end was 3 hours ago: completed, absentees marked, report sent. */
    public int autoComplete() {
        Instant cutoff = Instant.now().minus(COMPLETE_AFTER);
        int n = 0;
        for (Event e : events.findByStatusOrderByStartAtAsc(EventStatus.ONGOING)) {
            Instant end = e.getEndAt() != null ? e.getEndAt() : e.getStartAt();
            if (end.isAfter(cutoff)) continue;
            try { attendance.finish(e, null); n++; }
            catch (Exception ex) { log.warn("Could not complete event {}: {}", e.getId(), ex.getMessage()); }
        }
        return n;
    }

    // ---------- weekly nudge ----------

    public static final String NUDGE = "Tick the days you are free (or a weekday for every week), so we can find volunteering for you.";

    /** Verified students with no free day in the next 14 days, nudged at most once a week. Days off (exams, a trip) are respected. */
    public int nudgeFreeDays() {
        Instant now = Instant.now(), weekAgo = now.minus(Duration.ofDays(7));
        LocalDate today = Ist.today();
        Map<Long, Availability> byUser = new HashMap<>();
        for (Availability a : availability.findAll()) byUser.put(a.getUser().getId(), a);
        int n = 0;
        for (StudentProfile p : profiles.findByStatus(ProfileStatus.VERIFIED)) {
            User u = p.getUser();
            Availability a = byUser.get(u.getId());
            if (a != null && (a.freeDaysAhead(today, 14) > 0 || a.off().stream().anyMatch(d -> !d.isBefore(today)))) continue;
            if (a != null && a.getLastNudgeAt() != null && a.getLastNudgeAt().isAfter(weekAgo)) continue;
            if (a == null) { a = new Availability(); a.setUser(u); }
            a.setLastNudgeAt(now); availability.save(a);
            notifications.save(new Notification(u.getId(), "AVAILABILITY_NUDGE", null, NUDGE));
            n++;
        }
        return n;
    }
}
