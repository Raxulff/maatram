package org.maatram.service;

import org.maatram.dto.EventDtos.*;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.*;

@Service
public class EventService {
    private final EventRepository events;
    private final EventApplicationRepository applications;
    private final StudentProfileRepository profiles;
    private final AuditLogRepository audit;
    private final AllocationService allocation;
    private final EventInstructionRepository instructions;
    private final Notifier notifier;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private AvailabilityService availability;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private SpocService spocService;

    /** The zone of the student's college, or null when the college is not in the list. */
    @org.springframework.beans.factory.annotation.Autowired private CollegeIndex collegeIndex;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private AutoJoinService autoJoin;
    private String zoneOf(User student) {
        return profiles.findByUser(student).map(p -> collegeIndex.zoneOf(p.getCollege())).orElse(null);
    }
    /** An event with no zones is for everyone; a student whose college has no zone sees everything. */
    static boolean forZone(Event e, String zone) { return EventZones.forZone(e.getZone(), zone); }
    @org.springframework.beans.factory.annotation.Autowired private EventRoleRepository eventRoles;
    @org.springframework.beans.factory.annotation.Autowired private AttendanceRepository attendanceRepo;
    @org.springframework.beans.factory.annotation.Autowired @org.springframework.context.annotation.Lazy private AttendanceService attendanceService;

    public EventService(EventRepository events, EventApplicationRepository applications,
                        StudentProfileRepository profiles, AuditLogRepository audit, AllocationService allocation,
                        EventInstructionRepository instructions, Notifier notifier) {
        this.notifier = notifier;
        this.instructions = instructions;
        this.events = events; this.applications = applications; this.profiles = profiles; this.audit = audit;
        this.allocation = allocation;
    }

    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }

    public Event get(Long id) { return events.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more")); }

    private void validate(EventRequest r) {
        if (!r.endAt().isAfter(r.startAt())) throw err(HttpStatus.BAD_REQUEST, "endAt must be after startAt");
        if (r.applyDeadline().isAfter(r.startAt())) throw err(HttpStatus.BAD_REQUEST, "applyDeadline must be on or before startAt");
    }

    /**
     * Smart defaults for a new event: ends 3 hours after the start, applications close 48 hours before the start
     * (6 hours when that is already past; two hours from now for a home visit, which has to move fast), and the waitlist
     * buffer is 30% of the seats.
     */
    static EventRequest withDefaults(EventRequest r, String zone) {
        Instant now = Instant.now();
        Instant end = r.endAt() != null ? r.endAt() : r.startAt().plus(java.time.Duration.ofHours(3));
        Instant deadline = r.applyDeadline();
        if (deadline == null) {
            deadline = Boolean.TRUE.equals(r.privateVisit()) && r.startAt().isAfter(now.plus(HomeVisitService.ANSWER)) ? HomeVisitService.openUntil(now, r.startAt()) : r.startAt().minus(java.time.Duration.ofHours(48));
            if (!deadline.isAfter(now)) deadline = r.startAt().minus(java.time.Duration.ofHours(6));
            if (!deadline.isAfter(now)) throw err(HttpStatus.BAD_REQUEST, "This volunteering starts too soon to take applications. Choose a start at least 6 hours from now, or set the closing time yourself.");
        }
        boolean visit = Boolean.TRUE.equals(r.privateVisit());
        Integer capacity = visit ? Integer.valueOf(1) : r.capacity();                 // a home visit is done by one student
        Integer buffer = r.buffer() != null ? r.buffer() : visit ? 5 : (int) Math.ceil(r.capacity() * 0.3);
        return new EventRequest(r.title(), r.description(), r.venue(), zone, r.startAt(), end, deadline, capacity, buffer,
                r.whatsappLink(), r.locationLink(), r.venueLat(), r.venueLng(), r.privateVisit());
    }
    /** On edit, missing times keep the event's current ones. */
    private static EventRequest keepTimes(EventRequest r, Event e, String zone) {
        return new EventRequest(r.title(), r.description(), r.venue(), zone, r.startAt(),
                r.endAt() != null ? r.endAt() : e.getEndAt(), r.applyDeadline() != null ? r.applyDeadline() : e.getApplyDeadline(),
                Boolean.TRUE.equals(r.privateVisit()) ? Integer.valueOf(1) : r.capacity(), r.buffer(), r.whatsappLink(), r.locationLink(), r.venueLat(), r.venueLng(),
                r.privateVisit() != null ? r.privateVisit() : e.getPrivateVisit());
    }
    /** A zone in-charge's events always include their own zone; blank means just their zone. */
    private static String zoneFor(User actor, String zone) {
        if (actor.getRole() != Role.ZONE_INCHARGE) return zone;
        if (zone == null || zone.isBlank()) return actor.getZone();
        if (!EventZones.forZone(zone, actor.getZone())) throw err(HttpStatus.BAD_REQUEST, "Your volunteering must include your zone (" + actor.getZone() + ")");
        return zone;
    }

    private void apply(Event e, EventRequest r) {
        e.setTitle(r.title().trim()); e.setDescription(r.description()); e.setVenue(PlaceNames.tidy(r.venue()));
        e.setZone(r.zone() == null || r.zone().isBlank() ? null
                : String.join(", ", java.util.Arrays.stream(r.zone().split(",")).map(String::trim).filter(z -> !z.isEmpty()).map(org.maatram.service.Names::zone).distinct().toList()));
        e.setStartAt(r.startAt()); e.setEndAt(r.endAt()); e.setApplyDeadline(r.applyDeadline());
        e.setPrivateVisit(Boolean.TRUE.equals(r.privateVisit()) ? Boolean.TRUE : null);
        String link = r.whatsappLink() == null ? null : r.whatsappLink().trim();
        if (link != null && !link.isEmpty() && !link.matches("(?i)^https://\\S+$"))
            throw err(HttpStatus.BAD_REQUEST, "WhatsApp link must start with https://");
        e.setWhatsappLink(link == null || link.isEmpty() ? null : link);
        String loc = r.locationLink() == null ? null : r.locationLink().trim();
        if (loc == null || loc.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "The venue's Google Maps link is required");
        if (loc != null && !loc.isEmpty() && (!loc.matches("(?i)^https?://\\S+$") || loc.length() > 1000))
            throw err(HttpStatus.BAD_REQUEST, "The venue location link must start with http:// or https://");
        e.setLocationLink(loc == null || loc.isEmpty() ? null : loc);
        double[] pos = r.venueLat() != null && r.venueLng() != null ? new double[]{r.venueLat(), r.venueLng()} : AvailabilityService.coordsFromLink(e.getLocationLink());
        if (pos != null && !AvailabilityService.inIndia(pos[0], pos[1])) throw err(HttpStatus.BAD_REQUEST, "The venue position is not in India");
        e.setVenueLat(pos == null ? null : pos[0]); e.setVenueLng(pos == null ? null : pos[1]);
        e.setCapacity(r.capacity()); e.setBuffer(r.buffer() == null ? 0 : r.buffer());
    }

    private String snap(Event e) { return e.getTitle() + " [" + e.getStatus() + "] cap=" + e.getCapacity() + " buf=" + e.getBuffer(); }

    @Transactional
    public Event create(User actor, EventRequest r) {
        r = withDefaults(r, zoneFor(actor, r.zone()));
        validate(r);
        Event e = new Event();
        apply(e, r);
        e.setStatus(EventStatus.DRAFT);
        e.setCreatedBy(actor.getId());
        e = events.save(e);
        audit.save(new AuditLog(actor.getId(), "EVENT_CREATED", "event", e.getId(), null, snap(e), null));
        return e;
    }

    @Transactional
    public Event update(User actor, Long id, EventRequest r) {
        Event e = get(id);
        EventStatus st = e.getStatus();
        if (st == EventStatus.ONGOING || st == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "A running or finished volunteering can no longer be changed");
        if (actor.getRole() != Role.MODERATOR && r.title() != null && !r.title().trim().equals(e.getTitle()))
            throw err(HttpStatus.FORBIDDEN, "Only the Maatram office can rename a volunteering");
        r = keepTimes(r, e, zoneFor(actor, r.zone()));
        validate(r);
        String before = snap(e);
        Integer cap = e.getCapacity(), buf = e.getBuffer(); Instant deadline = e.getApplyDeadline();
        Instant oldStart = e.getStartAt(); String oldVenue = e.getVenue();
        apply(e, r);
        int homes = e.homeVisit() && homeVisitRepo != null ? homeVisitRepo.findByEventOrderByIdAsc(e).size() : 0;
        if (homes > 0) e.setCapacity(homes);                                   // one seat for each home, whatever else was changed
        if (st != EventStatus.DRAFT && st != EventStatus.PUBLISHED) {          // seats and deadline are fixed once applications have closed
            e.setCapacity(cap); e.setBuffer(buf); e.setApplyDeadline(deadline);
        }
        e = events.save(e);
        audit.save(new AuditLog(actor.getId(), "EVENT_UPDATED", "event", e.getId(), before, snap(e), null));
        boolean moved = !oldStart.equals(e.getStartAt());
        if (st == EventStatus.ALLOCATED && moved) allocation.askAgain(e);         // "I'm coming" was said for the old day
        if (st != EventStatus.DRAFT && (moved || !oldVenue.equals(e.getVenue())))
            notifyApplicants(e, st == EventStatus.ALLOCATED && moved ? EnumSet.of(ApplicationStatus.WAITLISTED) : EnumSet.of(ApplicationStatus.APPLIED, ApplicationStatus.SELECTED, ApplicationStatus.WAITLISTED),
                    "EVENT_UPDATED", moved ? e.getTitle() + " moved to " + Ist.when(e.getStartAt()) + ". Please check that you can still come." : "The place changed for " + e.getTitle() + ". Please check it.");
        return e;
    }

    private void notifyApplicants(Event e, Set<ApplicationStatus> statuses, String type, String message) {
        for (EventApplication a : applications.findByEvent(e))
            if (statuses.contains(a.getStatus())) notifier.to(a.getStudent(), type, e.getId(), message);
    }

    /** Deletes an event that has not started. Everyone who applied is told it was cancelled. */
    @Transactional
    public void delete(User actor, Long id) {
        Event e = get(id);
        if (e.getStatus() == EventStatus.ONGOING || e.getStatus() == EventStatus.COMPLETED)
            throw err(HttpStatus.CONFLICT, "A running or finished volunteering keeps its history and cannot be deleted");
        if (e.getStatus() != EventStatus.DRAFT)
            notifyApplicants(e, EnumSet.of(ApplicationStatus.APPLIED, ApplicationStatus.SELECTED, ApplicationStatus.WAITLISTED),
                    "EVENT_CANCELLED", e.getTitle() + " has been cancelled.");
        String before = snap(e);
        attendanceRepo.deleteAll(attendanceRepo.findByEvent(e));
        eventRoles.deleteAll(eventRoles.findByEvent(e));
        instructions.deleteAll(instructions.findByEventOrderByIdAsc(e));
        if (homeVisitRepo != null) homeVisitRepo.deleteAll(homeVisitRepo.findByEventOrderByIdAsc(e));
        applications.deleteAll(applications.findByEvent(e));
        events.delete(e);
        audit.save(new AuditLog(actor.getId(), "EVENT_DELETED", "event", id, before, null, null));
    }

    /** A new DRAFT with the same details, ready to adjust and publish. */
    @Transactional
    public Event duplicate(User actor, Long id) {
        Event src = get(id);
        Event e = new Event();
        e.setTitle("Copy of " + src.getTitle()); e.setDescription(src.getDescription()); e.setVenue(src.getVenue());
        e.setLocationLink(src.getLocationLink()); e.setZone(src.getZone()); e.setVenueLat(src.getVenueLat()); e.setVenueLng(src.getVenueLng());
        e.setStartAt(src.getStartAt()); e.setEndAt(src.getEndAt()); e.setApplyDeadline(src.getApplyDeadline());
        e.setCapacity(src.getCapacity()); e.setBuffer(src.getBuffer()); e.setWhatsappLink(src.getWhatsappLink()); e.setPrivateVisit(src.getPrivateVisit());
        e.setStatus(EventStatus.DRAFT); e.setCreatedBy(actor.getId());
        e = events.save(e);
        for (EventInstruction i : instructions.findByEventOrderByIdAsc(src)) {
            EventInstruction c = new EventInstruction(); c.setEvent(e); c.setType(i.getType()); c.setUrlOrText(i.getUrlOrText()); instructions.save(c);
        }
        audit.save(new AuditLog(actor.getId(), "EVENT_DUPLICATED", "event", e.getId(), "from #" + src.getId(), snap(e), null));
        return e;
    }

    /** A message to the people attached to an event: SELECTED, WAITLISTED or everyone who accepted. */
    @Transactional
    public int announce(User actor, Long id, String audience, String message) {
        Event e = get(id);
        String m = message == null ? "" : message.trim();
        if (m.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "Write the message first");
        if (m.length() > 500) throw err(HttpStatus.BAD_REQUEST, "The message can be at most 500 characters");
        Set<ApplicationStatus> who = switch (audience == null ? "" : audience.toUpperCase()) {
            case "SELECTED" -> EnumSet.of(ApplicationStatus.SELECTED);
            case "WAITLISTED" -> EnumSet.of(ApplicationStatus.WAITLISTED);
            case "ALL" -> EnumSet.of(ApplicationStatus.APPLIED, ApplicationStatus.SELECTED, ApplicationStatus.WAITLISTED);
            default -> throw err(HttpStatus.BAD_REQUEST, "Audience must be SELECTED, WAITLISTED or ALL");
        };
        int n = 0;
        for (EventApplication a : applications.findByEvent(e))
            if (who.contains(a.getStatus())) { notifier.to(a.getStudent(), "EVENT_ANNOUNCEMENT", e.getId(), e.getTitle() + ": " + m); n++; }
        audit.save(new AuditLog(actor.getId(), "EVENT_ANNOUNCEMENT", "event", e.getId(), null, audience + " (" + n + ")", m));
        return n;
    }

    @Transactional
    public Event publish(User actor, Long id) {
        Event e = get(id);
        if (e.getStatus() != EventStatus.DRAFT) throw err(HttpStatus.CONFLICT, "Only a draft can be published");
        if (!e.getApplyDeadline().isAfter(Instant.now())) throw err(HttpStatus.BAD_REQUEST, "applyDeadline is already in the past");
        String before = snap(e);
        e.setStatus(EventStatus.PUBLISHED);
        e = events.save(e);
        audit.save(new AuditLog(actor.getId(), "EVENT_PUBLISHED", "event", e.getId(), before, snap(e), null));
        tellStudents(e, "New volunteering: ", Set.of());
        return e;
    }
    /** Everybody who can come hears about it; who answered already does not. */
    private void tellStudents(Event e, String start, Set<Long> answered) {
        Set<Long> joined = autoJoin.forEvent(e);                   // students who let the app say yes for them: they are told that
        String by = " Say yes by " + Ist.when(e.getApplyDeadline()) + ".";
        for (var m : availability.matches(e, availability.people())) {
            if (joined.contains(m.user().getId()) || answered.contains(m.user().getId()) || m.tooFar()) continue;       // nobody hears about something they cannot say yes to
            notifier.to(m.user(), "EVENT_PUBLISHED", e.getId(), start + e.getTitle() + ", " + AvailabilityService.whenAndWhere(e, m.reach()) + "."
                    + (m.suits() ? " You are free that day." : "") + by);
        }
    }

    /**
     * Closed too early, or by mistake: students can say yes again until the new closing time. Every answer stays.
     * Without a time given: the old one if it is still far enough away, else 48, 24 or 6 hours before the start.
     */
    @Transactional
    public Event reopen(User actor, Long id, Instant until) {
        Event e = get(id);
        Instant now = Instant.now();
        if (e.getStatus() != EventStatus.APPLICATIONS_CLOSED) throw err(HttpStatus.CONFLICT, e.getStatus() == EventStatus.PUBLISHED ? "It is open already" : "Only a closed volunteering without seats can be opened again");
        if (!e.getStartAt().isAfter(now)) throw err(HttpStatus.CONFLICT, "The day is over. Copy it to plan it again on a new day.");
        Instant by = until != null ? until : reopenUntil(e, now);
        if (!by.isAfter(now) || by.isAfter(e.getStartAt())) throw err(HttpStatus.BAD_REQUEST, "Choose a closing time between now and the start");
        String before = snap(e);
        e.setStatus(EventStatus.PUBLISHED); e.setApplyDeadline(by);
        e = events.save(e);
        audit.save(new AuditLog(actor.getId(), "EVENT_REOPENED", "event", e.getId(), before, snap(e), "Until " + Ist.when(by)));
        Set<Long> answered = new HashSet<>();
        for (EventApplication a : applications.findByEvent(e)) answered.add(a.getStudent().getId());
        tellStudents(e, "Open again: ", answered);
        return e;
    }
    static Instant reopenUntil(Event e, Instant now) {
        Instant start = e.getStartAt(), soon = now.plus(java.time.Duration.ofHours(3));
        for (Instant t : List.of(e.getApplyDeadline(), start.minus(java.time.Duration.ofHours(48)), start.minus(java.time.Duration.ofHours(24)), start.minus(java.time.Duration.ofHours(6))))
            if (t.isAfter(soon) && !t.isAfter(start)) return t;
        return now.plus(java.time.Duration.between(now, start).dividedBy(2));
    }

    /** PUBLISHED -> APPLICATIONS_CLOSED. P3 will chain allocation after this step. */
    @Transactional
    public Event closeApplications(User actor, Long id) {
        Event e = get(id);
        if (e.getStatus() != EventStatus.PUBLISHED) throw err(HttpStatus.CONFLICT, "Only an open volunteering can be closed");
        return close(e, actor == null ? null : actor.getId());
    }

    private Event close(Event e, Long actorId) {
        String before = snap(e);
        e.setStatus(EventStatus.APPLICATIONS_CLOSED);
        e = events.save(e);
        audit.save(new AuditLog(actorId, actorId == null ? "APPLICATIONS_CLOSED_AUTO" : "APPLICATIONS_CLOSED", "event", e.getId(), before, snap(e), null));
        return e;
    }

    public List<Map<String, Object>> applicationsFor(Long eventId) {
        Event e = get(eventId);
        Set<Long> spocs = spocService.spocUserIds(e);
        List<Map<String, Object>> out = new ArrayList<>();
        List<EventApplication> all = applications.findByEvent(e);
        Map<Long, StudentProfile> profileOf = new HashMap<>();
        for (StudentProfile p : profiles.findByUserIn(all.stream().map(EventApplication::getStudent).toList())) profileOf.put(p.getUser().getId(), p);
        var accounts = allocation.accountsFor(e, all);
        for (EventApplication a : all) {
            var p = profileOf.get(a.getStudent().getId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId()); m.put("studentId", a.getStudent().getId()); m.put("email", a.getStudent().getEmail());
            m.put("name", p == null ? null : p.getName()); m.put("college", p == null ? null : p.getCollege());
            m.put("response", a.getResponse()); m.put("status", a.getStatus()); m.put("source", a.getSource());
            m.put("appliedAt", a.getAppliedAt()); m.put("eagerness", a.getEagerness());
            m.put("rank", a.getPriorityRank()); m.put("spoc", spocs.contains(a.getStudent().getId()));
            m.put("confirmed", a.isConfirmed()); m.put("confirmBy", a.getConfirmBy());
            m.put("confirmedAt", a.getConfirmedAt()); m.put("lateDrop", a.isLateDrop()); m.put("releasedAt", a.getReleasedAt());
            TurnService.put(m, accounts.get(a.getStudent().getId())); m.put("why", SeatReason.read(a));
            if (a.getStatus() == ApplicationStatus.SELECTED || a.getReleasedAt() != null) m.put("phone", p == null ? null : p.getPhone());        // for a call when somebody does not answer
            out.add(m);
        }
        return out;
    }

    // ---------- student side ----------

    private void requireVerified(User student) {
        var p = profiles.findByUser(student).orElseThrow(() -> err(HttpStatus.FORBIDDEN, "Complete onboarding first"));
        if (p.getStatus() != ProfileStatus.VERIFIED) throw err(HttpStatus.FORBIDDEN, "Your profile must be verified first");
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false) private HomeVisitService homeVisits;
    @org.springframework.beans.factory.annotation.Autowired(required = false) private HomeVisitRepository homeVisitRepo;
    @org.springframework.beans.factory.annotation.Autowired private TurnService turns;
    private StudentEventView view(Event e, EventApplication a, User student) { return view(e, a, student, availability.planOf(student), attendanceRepo.findByEventAndStudent(e, student).map(Attendance::completed).orElse(false), turns.own(student, applications.findByStudent(student))); }
    private StudentEventView view(Event e, EventApplication a, User student, AvailabilityService.Plan plan, boolean present, TurnService.Own own) {
        String fit = AvailabilityService.fit(plan.days(), AvailabilityService.days(e.getStartAt(), e.getEndAt()));
        var reach = AvailabilityService.reach(plan.days(), plan.college(), e);
        boolean mine = a != null && a.getStatus() == ApplicationStatus.SELECTED;
        String clash = e.getStatus() == EventStatus.COMPLETED ? null : SeatClash.among(plan.seats(), e).map(EventApplicationRepository.SeatTime::title).orElse(null);
        // a home visit shows no place until this student has it and says "I'm coming" (see HomeVisitService)
        HomeVisitService.Place place = e.homeVisit() ? homeVisits.placeFor(e, a, student) : null;
        boolean hide = place != null && !place.state().equals("SHOWN") && !place.state().equals("ASKED");
        Boolean within = reach == null ? null : !reach.tooFar();
        String venue = place != null ? place.venue() : e.getVenue(), link = place != null ? place.link() : e.getLocationLink();
        Double km = hide ? null : place != null && place.km() != null ? place.km() : reach == null ? null : reach.distanceKm();
        // before the seats are given: where does the student stand, and what does coming bring?
        boolean open = e.getStatus() == EventStatus.PUBLISHED || e.getStatus() == EventStatus.APPLICATIONS_CLOSED;
        TurnService.Account mineNow = open ? own.at(e) : null;
        return new StudentEventView(e.getId(), e.getTitle(), e.getDescription(), venue, e.getZone(), link, e.getStartAt(),
                e.getEndAt(), e.getApplyDeadline(), e.getStatus().name(),
                a == null ? null : a.getResponse().name(), a == null ? null : a.getStatus().name(),
                a == null || a.getEagerness() == null ? null : a.getEagerness().name(),
                a == null ? MAX_EDITS : Math.max(0, MAX_EDITS - a.getEditCount()), fit,
                km, reach == null ? null : reach.travelKm(), reach == null || hide ? null : reach.from(),
                e.getCapacity(), applications.countByEventAndResponse(e, ApplicationResponse.ACCEPTED),
                a != null && a.isAutoJoined(),
                a == null || a.getConfirmedAt() != null ? null : a.getConfirmBy(), a != null && a.isConfirmed(), a != null && a.isLateDrop(),
                e.homeVisit(), within, e.getPriority(), mine ? 0 : allocation.openSeats(e), clash, SeatReason.read(a), e.practice(), present,
                place == null ? null : place.state(), mineNow == null || mineNow.rest() == null ? null : mineNow.rest().title(), mineNow != null && mineNow.rest() != null && mineNow.rest().missed(),
                mineNow == null ? null : mineNow.count(), mineNow == null ? null : mineNow.next(), mineNow != null && mineNow.missed() > 0, e.practice() || e.getStatus() == EventStatus.COMPLETED && !present ? 0 : TurnService.worth(e),
                a != null && a.getReleasedAt() != null && a.getStatus() == ApplicationStatus.WITHDRAWN);
    }

    /** The numbers of the office list, for every volunteering: who said yes, who has a seat, who confirmed it, who is waiting, and on the day who is present. */
    public Map<Long, Map<String, Long>> numbers(Collection<Event> list) {
        Map<Long, EventApplicationRepository.Numbers> byEvent = new HashMap<>(); Map<Long, Long> present = new HashMap<>();
        for (var n : applications.numbers()) byEvent.put(n.eventId(), n);
        for (var n : attendanceRepo.perEvent(AttendanceStatus.PRESENT)) present.put(n.id(), n.n());
        var none = new EventApplicationRepository.Numbers(null, 0L, 0L, 0L, 0L, 0L);
        Map<Long, Map<String, Long>> out = new HashMap<>();
        for (Event e : list) {
            var n = byEvent.getOrDefault(e.getId(), none);
            out.put(e.getId(), Map.of("yes", n.yes(), "seated", n.seated(), "waiting", n.waiting(), "confirmed", n.confirmed(), "awaitingConfirm", n.awaiting(), "present", present.getOrDefault(e.getId(), 0L),
                    "openSeats", AllocationService.seatsStillMove(e) ? Math.max(0, e.getCapacity() - n.seated()) : 0L));
        }
        return out;
    }

    /** "I'm coming": the selected student confirms their seat. */
    @Transactional
    public StudentEventView confirm(User student, Long eventId) {
        requireVerified(student);
        EventApplication a = allocation.confirm(student, eventId);
        return view(a.getEvent(), a, student);
    }

    public record ReportRequest(String text, Integer count, String link) {}
    /** The details can still be written this long after the end: nobody has to type while they are planting. */
    public static final java.time.Duration DETAILS_AFTER = java.time.Duration.ofHours(48);
    static boolean detailsOpen(Event e) {
        return e.getStatus() == EventStatus.ONGOING || (e.getStatus() == EventStatus.ALLOCATED && !e.getStartAt().isAfter(Instant.now()))
                || (e.getStatus() == EventStatus.COMPLETED && e.getEndAt().isAfter(Instant.now().minus(DETAILS_AFTER)));
    }
    /** A seated student fills what they did: during the volunteering or up to two days after it. */
    @Transactional
    public Map<String, Object> saveReport(User student, Long eventId, ReportRequest r) {
        requireVerified(student);
        Event e = get(eventId);
        EventApplication a = applications.findByEventAndStudent(e, student).orElseThrow(() -> err(HttpStatus.FORBIDDEN, "You do not have a seat at this volunteering"));
        if (a.getStatus() != ApplicationStatus.SELECTED) throw err(HttpStatus.FORBIDDEN, "Only students with a seat fill the details");
        if (!detailsOpen(e)) throw err(HttpStatus.CONFLICT, e.getStatus() == EventStatus.COMPLETED ? "The details form closed two days after the volunteering" : "You can write this when the volunteering has started");
        if (attendanceRepo.findByEventAndStudent(e, student).map(x -> x.getStatus() == AttendanceStatus.ABSENT).orElse(false))
            throw err(HttpStatus.CONFLICT, "You are marked absent. If you were there, tell your in-charge first.");
        String text = r == null || r.text() == null ? "" : r.text().trim();
        if (text.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "Write what you did");
        if (text.length() > 2000) throw err(HttpStatus.BAD_REQUEST, "Please keep it under 2000 characters");
        if (r.count() != null && (r.count() < 0 || r.count() > 100000)) throw err(HttpStatus.BAD_REQUEST, "The count looks wrong");
        String link = r.link() == null ? "" : r.link().trim();
        if (!link.isEmpty() && (!link.matches("(?i)^https://\\S+$") || link.length() > 1000)) throw err(HttpStatus.BAD_REQUEST, "The photos link must start with https://");
        a.setReportText(text); a.setReportCount(r.count()); a.setReportLink(link.isEmpty() ? null : link); a.setReportAt(Instant.now());
        applications.save(a);
        attendanceService.countDone(e, student, r.count());
        return reportOf(a);
    }
    public static Map<String, Object> reportOf(EventApplication a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("filled", a.getReportAt() != null); m.put("text", a.getReportText()); m.put("count", a.getReportCount()); m.put("link", a.getReportLink()); m.put("at", a.getReportAt());
        return m;
    }
    public Map<String, Object> myReport(User student, Long eventId) {
        Event e = get(eventId);
        Map<String, Object> m = new LinkedHashMap<>(applications.findByEventAndStudent(e, student).map(EventService::reportOf).orElse(Map.of("filled", false)));
        boolean absent = attendanceRepo.findByEventAndStudent(e, student).map(x -> x.getStatus() == AttendanceStatus.ABSENT).orElse(false);
        m.put("absent", absent); m.put("open", detailsOpen(e) && !absent);
        return m;
    }

    /** After the first answer a student may change it this many times; after that they can only decline. */
    public static final int MAX_EDITS = 2;

    public List<StudentEventView> listForStudent(User student) {
        requireVerified(student);
        Map<Long, EventApplication> mine = new HashMap<>();
        for (EventApplication a : applications.findByStudent(student)) mine.put(a.getEvent().getId(), a);
        String zone = zoneOf(student); boolean guest = Who.guest(student);
        List<Event> visible = new ArrayList<>(guest ? List.of() : events.findByStatusOrderByStartAtAsc(EventStatus.PUBLISHED).stream().filter(e -> forZone(e, zone)).toList());
        for (Event e : events.practices()) if (e.getStatus() != EventStatus.DRAFT && (mine.containsKey(e.getId()) || inPractice(e, student))) visible.add(e);
        // After closing, a student keeps seeing events they applied to so they can read their result.
        for (EventApplication a : mine.values())
            if (!a.getEvent().practice() && a.getEvent().getStatus() != EventStatus.PUBLISHED && a.getEvent().getStatus() != EventStatus.DRAFT) visible.add(a.getEvent());
        // seats nobody has: anybody of these zones can still take one
        if (!guest) for (Event e : events.findByStatusOrderByStartAtAsc(EventStatus.ALLOCATED))
            if (!mine.containsKey(e.getId()) && forZone(e, zone) && allocation.openSeats(e) > 0) visible.add(e);
        Set<Long> there = new HashSet<>(), listed = new HashSet<>();
        for (Event e : visible) listed.add(e.getId());
        for (Attendance a : attendanceRepo.findByStudent(student)) if (a.completed()) { there.add(a.getEvent().getId()); if (listed.add(a.getEvent().getId())) visible.add(a.getEvent()); }        // came without a seat and was added at the venue
        visible.sort(Comparator.comparing(Event::getStartAt));
        List<StudentEventView> out = new ArrayList<>();
        var plan = availability.planOf(student); var own = turns.own(student, new ArrayList<>(mine.values()));
        for (Event e : visible) out.add(view(e, mine.get(e.getId()), student, plan, there.contains(e.getId()), own));
        return out;
    }

    @org.springframework.beans.factory.annotation.Autowired private NotificationRepository notificationRepo;
    /** A practice run is only there for its sample students and for whoever joined it with its QR. */
    private boolean inPractice(Event e, User student) {
        if (Who.sample(student)) return true;
        Long first = events.firstOf(e.getPracticeFrom());
        return Who.guest(student) ? student.getEmail().startsWith(first + "-") : notificationRepo.existsByUserIdAndEventIdAndType(student.getId(), first, PracticeService.INVITE);
    }

    @Transactional
    public StudentEventView respond(User student, Long eventId, ApplicationResponse response, Eagerness eagerness) {
        requireVerified(student);
        Event e = get(eventId);
        if (e.practice() ? !inPractice(e, student) : Who.guest(student)) throw err(HttpStatus.NOT_FOUND, "This volunteering does not exist any more");
        if (e.getStatus() == EventStatus.PUBLISHED && !e.practice() && !forZone(e, zoneOf(student)))
            throw err(HttpStatus.FORBIDDEN, "This volunteering is for students of other zones");
        if (e.getStatus() == EventStatus.ALLOCATED && response == ApplicationResponse.ACCEPTED) {
            if (!AllocationService.seatsStillMove(e)) throw err(HttpStatus.CONFLICT, "The seats are fixed now. Come to the venue and ask the in-charge if somebody is missing.");
            if (!e.practice()) {
                if (!forZone(e, zoneOf(student))) throw err(HttpStatus.FORBIDDEN, "This volunteering is for students of other zones");
                requirePossible(e, availability.planOf(student));
            }
            EventApplication a = allocation.takeOpenSeat(student, e.getId());
            if (!e.practice()) availability.tick(student, e);
            return view(a.getEvent(), a, student);
        }
        if (e.getStatus() == EventStatus.ALLOCATED) {
            EventApplication existing = applications.findByEventAndStudent(e, student)
                    .orElseThrow(() -> err(HttpStatus.CONFLICT, "Applications are closed for this volunteering"));
            allocation.declineAfterAllocation(student, existing);
            return view(e, existing, student);
        }
        EventApplication a = applications.findByEventAndStudent(e, student).orElse(null);
        boolean closed = e.getStatus() != EventStatus.PUBLISHED || !e.getApplyDeadline().isAfter(Instant.now());
        // a "no" works until the seats are given: nobody should get a seat they cannot use
        boolean backOut = response == ApplicationResponse.DECLINED && a != null && a.getStatus() == ApplicationStatus.APPLIED && (e.getStatus() == EventStatus.PUBLISHED || e.getStatus() == EventStatus.APPLICATIONS_CLOSED);
        if (closed && !backOut) throw err(HttpStatus.CONFLICT, "Applications are closed for this volunteering");
        if (a == null) {
            a = new EventApplication();
            a.setEvent(e); a.setStudent(student);
        } else if (a.getStatus() != ApplicationStatus.APPLIED && a.getStatus() != ApplicationStatus.WITHDRAWN) {
            throw err(HttpStatus.CONFLICT, "Your application can no longer be changed");
        }
        if (response == ApplicationResponse.ACCEPTED && !e.practice()) requirePossible(e, availability.planOf(student));
        Eagerness newEagerness = response == ApplicationResponse.ACCEPTED ? (eagerness == null ? Eagerness.MEDIUM : eagerness) : null;
        if (a.getId() != null) {
            if (a.getResponse() == response && a.getEagerness() == newEagerness) return view(e, a, student);   // nothing changed
            if (a.getEditCount() >= MAX_EDITS && response != ApplicationResponse.DECLINED)
                throw err(HttpStatus.CONFLICT, "You have already changed your answer " + MAX_EDITS + " times. You can still decline.");
            a.setEditCount(a.getEditCount() + 1);
        }
        boolean onlyEagernessChanged = a.getId() != null && a.getResponse() == ApplicationResponse.ACCEPTED && response == ApplicationResponse.ACCEPTED;
        a.setResponse(response);
        a.setStatus(response == ApplicationResponse.ACCEPTED ? ApplicationStatus.APPLIED : ApplicationStatus.WITHDRAWN);
        a.setEagerness(newEagerness);
        if (!onlyEagernessChanged) a.setAppliedAt(Instant.now());          // changing only how eager you are keeps your place in the queue
        a = applications.save(a);
        allocation.settled(student, e);
        if (response == ApplicationResponse.ACCEPTED && !e.practice()) availability.tick(student, e);
        return view(e, a, student);
    }
    /** Nobody can say yes to a place out of reach, or to two places at the same time. */
    private static void requirePossible(Event e, AvailabilityService.Plan plan) {
        SeatClash.among(plan.seats(), e).ifPresent(s -> { throw err(HttpStatus.CONFLICT, "You already have a seat at " + s.title() + " at that time (" + Ist.when(s.startAt()) + "). Give that seat back first if you would rather come here."); });
        var reach = AvailabilityService.reach(plan.days(), plan.college(), e);
        if (reach == null || !reach.tooFar()) return;
        if (e.homeVisit()) throw err(HttpStatus.CONFLICT, "This home visit is beyond your travel range. Change your travel range in Availability if you can go further.");
        throw err(HttpStatus.CONFLICT, "This is about " + Math.round(reach.distanceKm()) + " km from your " + reach.from().replace("where you are now", "current location") + ", beyond your travel range of "
                + reach.travelKm() + " km. Change your travel range in Availability if you can go that far.");
    }

    // ---------- instructions (P4) ----------

    private static final java.util.Set<EventStatus> DETAIL_STATUSES =
            java.util.EnumSet.of(EventStatus.ALLOCATED, EventStatus.ONGOING, EventStatus.COMPLETED);

    public List<EventInstruction> instructionsFor(Long eventId) { return instructions.findByEventOrderByIdAsc(get(eventId)); }

    @Transactional
    public EventInstruction addInstruction(User actor, Long eventId, InstructionRequest r) {
        Event e = get(eventId);
        if (e.getStatus() == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "This volunteering is finished, so instructions can no longer be changed");
        String v = r.urlOrText().trim();
        if (r.type() == EventInstruction.Type.NOTE && v.length() > 2000) throw err(HttpStatus.BAD_REQUEST, "A note can be at most 2000 characters");
        if (r.type() == EventInstruction.Type.VIDEO && !v.matches("(?i)^https?://\\S+$"))
            throw err(HttpStatus.BAD_REQUEST, "A video instruction needs an http(s) link");
        EventInstruction i = new EventInstruction();
        i.setEvent(e); i.setType(r.type()); i.setUrlOrText(v);
        i = instructions.save(i);
        audit.save(new AuditLog(actor.getId(), "INSTRUCTION_ADDED", "event", e.getId(), null, r.type() + " #" + i.getId(), null));
        return i;
    }

    @Transactional
    public void deleteInstruction(User actor, Long eventId, Long instructionId) {
        EventInstruction i = instructions.findById(instructionId).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Instruction not found"));
        if (!i.getEvent().getId().equals(eventId)) throw err(HttpStatus.NOT_FOUND, "Instruction not found");
        if (i.getEvent().getStatus() == EventStatus.COMPLETED) throw err(HttpStatus.CONFLICT, "This volunteering is finished, so instructions can no longer be changed");
        instructions.delete(i);
        audit.save(new AuditLog(actor.getId(), "INSTRUCTION_DELETED", "event", eventId, "#" + instructionId, null, null));
    }

    /** WhatsApp link and instructions: SELECTED students only, once the event is allocated. Everyone else gets 403. */
    public EventDetails detailsForStudent(User student, Long eventId) {
        Event e = get(eventId);
        EventApplication a = applications.findByEventAndStudent(e, student).orElse(null);
        if (a == null || a.getStatus() != ApplicationStatus.SELECTED || !DETAIL_STATUSES.contains(e.getStatus()))
            throw err(HttpStatus.FORBIDDEN, "Only selected students can see this");
        return new EventDetails(e.getWhatsappLink(), instructions.findByEventOrderByIdAsc(e));
    }
}
