package org.maatram.service;

import org.maatram.dto.AuthDtos.AuthResponse;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * A practice run shows somebody the whole way of a volunteering in a few minutes, with one single real account.
 * Sample students say yes, get seats, confirm, come to the venue and scan the QR, and everybody in the room can join
 * with their own phone. All of it goes through the same code as a real volunteering (answers, seat rule, waiting list,
 * QR attendance, report); only the days in between are skipped. Nobody else is told, it counts for nobody, and it is
 * deleted afterwards.
 */
@Service
public class PracticeService {
    private static final Logger log = LoggerFactory.getLogger(PracticeService.class);
    public static final int SEATS = 8, WAITING = 3, PEOPLE = 18, MOST_GUESTS = 60;
    public static final Duration LASTS = Duration.ofHours(8);
    /** The message a real student gets for joining; it is also how the app knows that they did. */
    public static final String INVITE = "PRACTICE";

    private final EventRepository events; private final EventApplicationRepository applications; private final AttendanceRepository attendanceRepo;
    private final EventRoleRepository roles; private final EventInstructionRepository instructions; private final NotificationRepository notifications;
    private final UserRepository users; private final StudentProfileRepository profiles; private final AvailabilityRepository availability; private final CollegeRepository colleges;
    private final EventService eventService; private final AllocationService allocation; private final AttendanceService attendance;
    private final AttendanceCodes codes; private final CollegeIndex collegeIndex; private final AuthService auth;

    public PracticeService(EventRepository events, EventApplicationRepository applications, AttendanceRepository attendanceRepo, EventRoleRepository roles, EventInstructionRepository instructions,
                           NotificationRepository notifications, UserRepository users, StudentProfileRepository profiles, AvailabilityRepository availability, CollegeRepository colleges,
                           EventService eventService, AllocationService allocation, AttendanceService attendance, AttendanceCodes codes, CollegeIndex collegeIndex, AuthService auth) {
        this.events = events; this.applications = applications; this.attendanceRepo = attendanceRepo; this.roles = roles; this.instructions = instructions; this.notifications = notifications;
        this.users = users; this.profiles = profiles; this.availability = availability; this.colleges = colleges;
        this.eventService = eventService; this.allocation = allocation; this.attendance = attendance; this.codes = codes; this.collegeIndex = collegeIndex; this.auth = auth;
    }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }

    // ---------------- the presenter ----------------

    /** A new practice run; an older one of the same person makes room. */
    @Transactional
    public Event start(User actor) {
        for (Event old : events.practices()) if (actor.getId().equals(old.getCreatedBy()) || over(old)) clear(old);
        Event e = new Event();
        var day = Ist.today().plusDays(2);
        e.setTitle("Practice: Palm seed plantation"); e.setVenue("Adyar river bank, Chennai"); e.setZone(actor.getRole() == Role.ZONE_INCHARGE ? actor.getZone() : null);
        e.setDescription("Plant palm seeds along the river with the local team. Bring a water bottle and a cap.");
        e.setLocationLink("https://www.google.com/maps/search/?api=1&query=13.0128,80.2707"); e.setVenueLat(13.0128); e.setVenueLng(80.2707);
        e.setStartAt(day.atTime(9, 0).atZone(Ist.ZONE).toInstant()); e.setEndAt(day.atTime(12, 0).atZone(Ist.ZONE).toInstant()); e.setApplyDeadline(day.minusDays(1).atTime(18, 0).atZone(Ist.ZONE).toInstant());
        e.setCapacity(SEATS); e.setBuffer(WAITING); e.setStatus(EventStatus.PUBLISHED); e.setCreatedBy(actor.getId()); e.setPracticeFrom(Instant.now());
        return events.save(e);
    }
    private static boolean over(Event e) { return e.getPracticeFrom().isBefore(Instant.now().minus(LASTS)); }
    public Optional<Event> current(User actor) { return events.practices().stream().filter(e -> actor.getId().equals(e.getCreatedBy()) && !over(e)).findFirst(); }
    public Event mine(User actor, Long id) {
        Event e = events.findById(id).filter(Event::practice).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "This practice run was deleted. Start a new one."));
        if (!actor.getId().equals(e.getCreatedBy()) && actor.getRole() != Role.MODERATOR) throw err(HttpStatus.NOT_FOUND, "This practice run was deleted. Start a new one.");
        return e;
    }

    /** The next step, or the next few sample students of a step. */
    public Map<String, Object> step(User actor, Long id, String step, int n) {
        Event e = mine(actor, id);
        int many = Math.max(1, Math.min(n, 6));
        switch (step) {
            case "yes" -> sayYes(e, many);
            case "seats" -> allocation.run(actor, id);
            case "coming" -> answerComing(e, many);
            case "day" -> theDay(actor, e);
            case "arrive" -> arrive(e, many);
            case "finish" -> { if (e.getStatus() == EventStatus.ONGOING) attendance.complete(actor, id); }
            default -> throw err(HttpStatus.BAD_REQUEST, "Unknown step");
        }
        return state(actor, id);
    }

    private void sayYes(Event e, int n) {
        if (e.getStatus() != EventStatus.PUBLISHED) return;
        Set<Long> answered = new HashSet<>();
        for (EventApplication a : applications.findByEvent(e)) answered.add(a.getStudent().getId());
        for (User u : cast(e)) {
            if (n == 0) return;
            if (answered.contains(u.getId())) continue;
            eventService.respond(u, e.getId(), ApplicationResponse.ACCEPTED, Eagerness.values()[(int) (u.getId() % 3)]); n--;
        }
    }
    private static final Map<Long, List<Long>> CAST = new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * The sample students of this run: some who waited before, some with volunteering points, and many who had a seat not
     * long ago. So every part of the seat rule can be seen, and somebody new still has a good chance.
     */
    List<User> cast(Event e) {
        List<Long> known = CAST.get(e.getId());
        if (known != null) { Map<Long, User> by = new HashMap<>(); for (User u : users.findAllById(known)) by.put(u.getId(), u); return known.stream().map(by::get).filter(Objects::nonNull).toList(); }
        List<User> pool = new ArrayList<>(profiles.findByStatus(ProfileStatus.VERIFIED).stream().filter(p -> Who.sample(p.getUser()) && EventZones.forZone(e.getZone(), collegeIndex.zoneOf(p.getCollege()))).map(StudentProfile::getUser).toList());
        if (pool.size() < PEOPLE) pool.addAll(makeUp(e, PEOPLE - pool.size()));
        Collections.shuffle(pool, new Random(e.getId()));
        Map<Long, Integer> points = allocation.pointsByStudent();
        var shares = allocation.sharesOf(e, pool.stream().map(User::getId).toList(), points);
        List<User> waited = new ArrayList<>(), helped = new ArrayList<>(), level = new ArrayList<>(), had = new ArrayList<>();
        for (User u : pool) { long c = Math.round(shares.get(u.getId()).credits() * 100); (c > 0 ? waited : c < 0 ? had : points.getOrDefault(u.getId(), 0) > 0 ? helped : level).add(u); }
        List<User> out = new ArrayList<>(waited.subList(0, Math.min(3, waited.size())));
        out.addAll(helped.subList(0, Math.min(2, helped.size())));
        for (List<User> rest : List.of(had, helped, level, waited)) for (User u : rest) if (out.size() < PEOPLE && !out.contains(u)) out.add(u);
        Collections.shuffle(out, new Random(e.getId() + 1));
        CAST.put(e.getId(), out.stream().map(User::getId).toList());
        return out;
    }
    private static final String[] NAMES = {"Aarthi", "Bharath", "Charu", "Dinesh", "Elakkiya", "Farhan", "Gayathri", "Hari", "Indhu", "Jeeva", "Kavya", "Logesh", "Meena", "Naveen", "Oviya", "Prakash", "Revathi", "Santhosh"};
    /** No sample students in this zone: a few are made, marked as samples like all the others. */
    private List<User> makeUp(Event e, int n) {
        List<String> names = colleges.findAll().stream().filter(c -> EventZones.forZone(e.getZone(), c.getZone())).map(College::getName).sorted().toList();
        List<User> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            User u = users.save(new User("practice." + e.getId() + "." + i + Who.SAMPLE));
            StudentProfile p = new StudentProfile();
            p.setUser(u); p.setName(NAMES[i % NAMES.length] + " " + (char) ('A' + (i * 7) % 26)); p.setCollege(names.isEmpty() ? "Sample college" : names.get(i % names.size()));
            p.setDegree("B.E."); p.setBranch("Computer Science"); p.setBatchStart(2024); p.setBatchEnd(2028); p.setStatus(ProfileStatus.VERIFIED); profiles.save(p);
            out.add(u);
        }
        return out;
    }

    /** "I'm coming", one after the other. The third one cannot come, so everybody sees the next student move up. */
    private void answerComing(Event e, int n) {
        if (e.getStatus() != EventStatus.ALLOCATED) return;
        for (; n > 0; n--) {
            List<EventApplication> all = applications.findByEvent(e);
            boolean gaveBack = all.stream().anyMatch(a -> a.getStatus() == ApplicationStatus.WITHDRAWN);
            long sure = all.stream().filter(a -> a.isConfirmed() && Who.sample(a.getStudent())).count();
            EventApplication next = all.stream().filter(a -> a.isAwaitingConfirm() && Who.sample(a.getStudent())).min(Comparator.comparing(EventApplication::getPriorityRank, Comparator.nullsLast(Comparator.naturalOrder()))).orElse(null);
            if (next == null) return;
            if (!gaveBack && sure >= 2) eventService.respond(next.getStudent(), e.getId(), ApplicationResponse.DECLINED, null);
            else allocation.confirm(next.getStudent(), e.getId());
        }
    }

    /** The days until then are skipped: it starts now, and attendance is open. Whoever joined with a phone keeps the seat. */
    private void theDay(User actor, Event e) {
        if (e.getStatus() != EventStatus.ALLOCATED) return;
        Instant now = Instant.now();
        e.setStartAt(now.minus(Duration.ofMinutes(5))); e.setEndAt(now.plus(Duration.ofMinutes(175))); events.save(e);
        for (EventApplication a : applications.findByEvent(e)) {
            if (a.isAwaitingConfirm()) { a.setConfirmedAt(now); applications.save(a); }
            if (a.getStatus() == ApplicationStatus.SELECTED && !Who.sample(a.getStudent()))
                notifications.save(new Notification(a.getStudent().getId(), "CHECKIN_OPEN", e.getId(), e.getTitle() + " starts now. Scan the QR your in-charge shows and you are marked present."));
        }
        attendance.open(actor, e.getId());
    }

    /** The next sample students scan the QR at the venue. The last one does not come, so the report has something to say. */
    private void arrive(Event e, int n) {
        if (e.getStatus() != EventStatus.ONGOING) return;
        List<User> left = toCome(e);
        for (User u : left.subList(0, Math.min(n, left.size())))
            attendance.checkIn(u, new AttendanceService.CheckIn(codes.venue(e.getId(), System.currentTimeMillis() / AttendanceCodes.VENUE_STEP), null, null, null, null, null));
    }
    private List<User> toCome(Event e) {
        Set<Long> here = new HashSet<>();
        for (Attendance a : attendanceRepo.findByEvent(e)) here.add(a.getStudent().getId());
        List<User> seated = applications.findByEvent(e).stream().filter(a -> a.getStatus() == ApplicationStatus.SELECTED && Who.sample(a.getStudent()))
                .sorted(Comparator.comparing(EventApplication::getPriorityRank, Comparator.nullsLast(Comparator.naturalOrder()))).map(EventApplication::getStudent).toList();
        return seated.size() < 2 ? List.of() : seated.subList(0, seated.size() - 1).stream().filter(u -> !here.contains(u.getId())).toList();
    }

    /** Everything the page shows, read again every two seconds: so only what is stored, nothing is worked out. */
    @Transactional(readOnly = true)
    public Map<String, Object> state(User actor, Long id) {
        Event e = mine(actor, id);
        List<EventApplication> all = applications.findByEvent(e); Map<Long, Attendance> marks = new HashMap<>();
        for (Attendance a : attendanceRepo.findByEvent(e)) marks.put(a.getStudent().getId(), a);
        Set<User> people = new LinkedHashSet<>(); for (EventApplication a : all) people.add(a.getStudent()); for (Attendance a : marks.values()) people.add(a.getStudent());
        Map<Long, StudentProfile> who = new HashMap<>();
        if (!people.isEmpty()) for (StudentProfile p : profiles.findByUserIn(people)) who.put(p.getUser().getId(), p);
        List<Map<String, Object>> rows = new ArrayList<>(); Set<Long> listed = new HashSet<>();
        for (EventApplication a : all) {
            boolean gaveBack = a.getStatus() == ApplicationStatus.WITHDRAWN && a.getPriorityRank() != null;
            if (a.getResponse() != ApplicationResponse.ACCEPTED && !gaveBack) continue;
            Map<String, Object> m = person(a.getStudent(), who, marks.get(a.getStudent().getId())); listed.add(a.getStudent().getId());
            m.put("status", a.getStatus()); m.put("place", a.getPriorityRank()); m.put("why", SeatReason.read(a)); m.put("sure", a.isConfirmed()); m.put("gaveBack", gaveBack); m.put("at", a.getAppliedAt());
            rows.add(m);
        }
        for (Attendance a : marks.values()) if (listed.add(a.getStudent().getId())) rows.add(person(a.getStudent(), who, a));                 // came without a seat
        rows.sort(Comparator.comparing((Map<String, Object> m) -> m.get("place") == null ? Integer.MAX_VALUE : (Integer) m.get("place")).thenComparing(m -> String.valueOf(m.get("at"))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", e.getId()); out.put("title", e.getTitle()); out.put("venue", e.getVenue()); out.put("status", e.getStatus()); out.put("startAt", e.getStartAt()); out.put("endAt", e.getEndAt()); out.put("applyDeadline", e.getApplyDeadline());
        out.put("capacity", e.getCapacity()); out.put("join", codes.practice(e.getId())); out.put("rows", rows); out.put("samples", PEOPLE);
        out.put("more", switch (e.getStatus()) {                                                             // are there sample students left for this step?
            case PUBLISHED -> all.stream().filter(a -> Who.sample(a.getStudent())).count() < PEOPLE;
            case ALLOCATED -> all.stream().anyMatch(a -> a.isAwaitingConfirm() && Who.sample(a.getStudent()));
            case ONGOING -> !toCome(e).isEmpty();
            default -> false; });
        return out;
    }
    private static Map<String, Object> person(User u, Map<Long, StudentProfile> who, Attendance mark) {
        StudentProfile p = who.get(u.getId()); Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId()); m.put("name", p == null ? "Student" : p.getName()); m.put("college", p == null || Who.guest(u) ? "" : p.getCollege());
        m.put("phone", !Who.sample(u)); m.put("mark", mark == null ? null : mark.getStatus());                                          // phone: a person in this room
        return m;
    }

    // ---------------- everybody in the room ----------------

    private Event joined(String code) {
        Long id = codes.readPractice(code);
        Event e = id == null ? null : events.findById(id).filter(x -> x.practice() && !over(x)).orElse(null);
        if (e == null) throw err(HttpStatus.GONE, "This practice run is over. Ask for the new QR.");
        return e;
    }
    public Map<String, Object> look(String code) { Event e = joined(code); return Map.of("id", e.getId(), "title", e.getTitle(), "status", e.getStatus()); }

    /** A real student joins with their own account. */
    @Transactional
    public Map<String, Object> join(User student, String code) {
        Event e = joined(code);
        if (Who.guest(student) ? !student.getEmail().startsWith(e.getId() + "-") : profiles.findByUser(student).map(p -> p.getStatus() != ProfileStatus.VERIFIED).orElse(true))
            throw err(HttpStatus.CONFLICT, "Your anchor has not checked your profile yet. You can join as a guest instead.");
        if (!Who.guest(student) && !notifications.existsByUserIdAndEventIdAndType(student.getId(), e.getId(), INVITE))
            notifications.save(new Notification(student.getId(), INVITE, e.getId(), "You joined a practice run. Nothing in it counts, and it is deleted afterwards."));
        return Map.of("id", e.getId());
    }
    /** Somebody without an account joins with a first name. The account belongs to this practice run and goes with it. */
    @Transactional
    public AuthResponse guest(String code, String name) {
        Event e = joined(code);
        String n = name == null ? "" : name.replaceAll("[^\\p{L}\\p{M}\\p{N} .'-]", "").trim().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "Write your first name");
        if (n.length() > 30) n = n.substring(0, 30).trim();
        if (users.findByEmailStartingWithAndEmailEndingWith(e.getId() + "-", Who.GUEST).size() >= MOST_GUESTS) throw err(HttpStatus.CONFLICT, "This practice run is full");
        User u = users.save(new User(e.getId() + "-" + UUID.randomUUID().toString().substring(0, 13) + Who.GUEST));
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName(n); p.setCollege("Guest of the practice run"); p.setDegree("-"); p.setBranch("-"); p.setStatus(ProfileStatus.VERIFIED);
        profiles.save(p);
        return auth.guestResponse(u, n);
    }

    // ---------------- afterwards ----------------

    /** Everything a practice run made is deleted: answers, seats, marks, messages, and its guests. */
    @Transactional
    public void clear(Event e) {
        attendanceRepo.deleteAll(attendanceRepo.findByEvent(e)); roles.deleteAll(roles.findByEvent(e)); instructions.deleteAll(instructions.findByEventOrderByIdAsc(e));
        applications.deleteAll(applications.findByEvent(e)); notifications.deleteAll(notifications.findByEventId(e.getId()));
        List<User> made = new ArrayList<>(users.findByEmailStartingWithAndEmailEndingWith(e.getId() + "-", Who.GUEST)); made.addAll(users.findByEmailStartingWithAndEmailEndingWith("practice." + e.getId() + ".", Who.SAMPLE));
        for (User u : made) { availability.findByUser(u).ifPresent(availability::delete); notifications.deleteAll(notifications.findByUserIdOrderByIdDesc(u.getId())); profiles.findByUser(u).ifPresent(profiles::delete); }
        users.deleteAll(made); events.delete(e); CAST.remove(e.getId());
    }
    /** One that somebody forgot goes by itself after a few hours. */
    @Transactional
    public int clearOld() {
        int n = 0;
        for (Event e : events.practices()) if (over(e)) { clear(e); n++; }
        if (n > 0) log.info("{} old practice runs deleted", n);
        return n;
    }
}
