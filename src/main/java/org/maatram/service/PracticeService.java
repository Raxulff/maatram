package org.maatram.service;

import org.maatram.allocation.TurnShow;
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
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * A practice run shows somebody the whole way of a volunteering in a few minutes, with one single real account: the office
 * plans it, the zone in-charge sends it to the students, an anchor checks somebody new, students say yes, the seats fill,
 * they come and scan the QR, get their certificate, and everybody sees what happened to the credits and who goes the next
 * time. Everybody in the room can join with their own phone. All of it goes through the same code as a real volunteering;
 * only the days in between are skipped. Nobody else is told, it counts for nobody, and it is deleted afterwards.
 * The volunteering of one run, the first one and the next ones, share the same practiceFrom. Everybody starts it with 0 credits.
 */
@Service
public class PracticeService {
    private static final Logger log = LoggerFactory.getLogger(PracticeService.class);
    public static final int SEATS = 8, PEOPLE = 18, MOST_SEATS = 30, MOST_GUESTS = 60;
    public static final Duration LASTS = Duration.ofHours(8);
    /** The message a real student gets for joining; it is also how the app knows that they did. */
    public static final String INVITE = "PRACTICE";
    private static final String MARK = "Practice: ";
    /** What comes after the first one. */
    private static final String[] NEXT = {"Tele verification", "Awareness camp", "School visit", "Lake clean-up", "Book collection"};

    private final EventRepository events; private final EventApplicationRepository applications; private final AttendanceRepository attendanceRepo;
    private final EventRoleRepository roles; private final EventInstructionRepository instructions; private final NotificationRepository notifications;
    private final UserRepository users; private final StudentProfileRepository profiles; private final AvailabilityRepository availability; private final CollegeRepository colleges;
    private final EventService eventService; private final AllocationService allocation; private final AttendanceService attendance; private final CreditService credits;
    private final AttendanceCodes codes; private final CollegeIndex collegeIndex; private final AuthService auth;

    public PracticeService(EventRepository events, EventApplicationRepository applications, AttendanceRepository attendanceRepo, EventRoleRepository roles, EventInstructionRepository instructions,
                           NotificationRepository notifications, UserRepository users, StudentProfileRepository profiles, AvailabilityRepository availability, CollegeRepository colleges,
                           EventService eventService, AllocationService allocation, AttendanceService attendance, CreditService credits, AttendanceCodes codes, CollegeIndex collegeIndex, AuthService auth) {
        this.events = events; this.applications = applications; this.attendanceRepo = attendanceRepo; this.roles = roles; this.instructions = instructions; this.notifications = notifications;
        this.users = users; this.profiles = profiles; this.availability = availability; this.colleges = colleges;
        this.eventService = eventService; this.allocation = allocation; this.attendance = attendance; this.credits = credits; this.codes = codes; this.collegeIndex = collegeIndex; this.auth = auth;
    }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private static ResponseStatusException gone() { return err(HttpStatus.NOT_FOUND, "This practice run was deleted. Start a new one."); }

    // ---------------- the presenter ----------------

    /** What the office writes down. Everything has a sensible value already. */
    public record Plan(String title, String venue, Integer seats) {}

    /** A new practice run, planned but not sent yet; an older one of the same person makes room. */
    @Transactional
    public Event start(User actor, Plan plan) {
        for (List<Event> run : runs()) if (actor.getId().equals(run.get(0).getCreatedBy()) || over(run.get(0))) clear(run.get(0));
        String title = plan == null || plan.title() == null ? "" : plan.title().trim(), venue = plan == null || plan.venue() == null ? "" : plan.venue().trim();
        int seats = plan == null || plan.seats() == null ? SEATS : plan.seats();
        if (seats < 1 || seats > MOST_SEATS) throw err(HttpStatus.BAD_REQUEST, "Between 1 and " + MOST_SEATS + " seats");
        if (title.length() > 80 || venue.length() > 120) throw err(HttpStatus.BAD_REQUEST, "Please keep it a little shorter");
        Event e = blank(actor, title.isEmpty() ? "Palm seed plantation" : title, venue.isEmpty() ? "Adyar river bank, Chennai" : PlaceNames.tidy(venue), seats, 2, Instant.now().truncatedTo(ChronoUnit.MILLIS));
        e.setStatus(EventStatus.DRAFT); e = events.save(e);
        newcomer(e);
        return e;
    }
    private Event blank(User actor, String title, String venue, int seats, int inDays, Instant from) {
        Event e = new Event(); var day = Ist.today().plusDays(inDays);
        e.setTitle(MARK + title); e.setVenue(venue); e.setZone(actor.getRole() == Role.ZONE_INCHARGE ? actor.getZone() : null);
        e.setDescription("Work together with the local team. Bring a water bottle and a cap.");
        e.setLocationLink("https://www.google.com/maps/search/?api=1&query=13.0128,80.2707"); e.setVenueLat(13.0128); e.setVenueLng(80.2707);
        e.setStartAt(day.atTime(9, 0).atZone(Ist.ZONE).toInstant()); e.setEndAt(day.atTime(12, 0).atZone(Ist.ZONE).toInstant()); e.setApplyDeadline(day.minusDays(1).atTime(18, 0).atZone(Ist.ZONE).toInstant());
        e.setCapacity(seats); e.setBuffer((int) Math.ceil(seats * 0.4)); e.setCreatedBy(actor.getId()); e.setPracticeFrom(from);
        return e;
    }
    private static boolean over(Event e) { return e.getPracticeFrom().isBefore(Instant.now().minus(LASTS)); }
    /** Every run with its volunteering, the first one first. */
    private Collection<List<Event>> runs() {
        Map<String, List<Event>> m = new LinkedHashMap<>();
        for (Event e : events.practices()) m.computeIfAbsent(e.getCreatedBy() + "/" + e.getPracticeFrom(), k -> new ArrayList<>()).add(0, e);         // the newest comes first out of the database
        return m.values();
    }
    private List<Event> runOf(Event e) { return runs().stream().filter(r -> r.stream().anyMatch(x -> x.getId().equals(e.getId()))).findFirst().orElse(List.of(e)); }
    public Optional<Event> current(User actor) { return runs().stream().filter(r -> actor.getId().equals(r.get(0).getCreatedBy()) && !over(r.get(0))).map(r -> r.get(r.size() - 1)).findFirst(); }
    public Event mine(User actor, Long id) {
        Event e = events.findById(id).filter(Event::practice).orElseThrow(PracticeService::gone);
        if (!actor.getId().equals(e.getCreatedBy()) && actor.getRole() != Role.MODERATOR) throw gone();
        return e;
    }

    /** The next step, or the next few sample students of a step. */
    public Map<String, Object> step(User actor, Long id, String step, int n) {
        Event e = mine(actor, id);
        int many = Math.max(1, Math.min(n, 6));
        switch (step) {
            case "send" -> { if (e.getStatus() == EventStatus.DRAFT) { e.setStatus(EventStatus.PUBLISHED); events.save(e); } }
            case "verify" -> newOne(e).filter(p -> p.getStatus() == ProfileStatus.PENDING).ifPresent(p -> { p.setStatus(ProfileStatus.VERIFIED); p.setVerifiedAt(Instant.now()); profiles.save(p); });
            case "yes" -> sayYes(e, many);
            case "seats" -> allocation.run(actor, id);
            case "coming" -> answerComing(e, many);
            case "day" -> theDay(actor, e);
            case "arrive" -> arrive(e, many);
            case "finish" -> { if (e.getStatus() == EventStatus.ONGOING) attendance.complete(actor, id); }
            case "again" -> e = again(actor, e);
            default -> throw err(HttpStatus.BAD_REQUEST, "Unknown step");
        }
        return state(actor, e.getId());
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

    // ---------------- the sample students ----------------

    private static final Map<Long, List<Long>> CAST = new java.util.concurrent.ConcurrentHashMap<>();
    /** The sample students of this run, a few from each of several colleges and years, and the new one when the anchor has checked them. */
    List<User> cast(Event e) {
        Long first = runOf(e).get(0).getId();
        List<Long> known = CAST.computeIfAbsent(first, k -> choose(e, first).stream().map(User::getId).toList());
        Map<Long, User> by = users.findAllById(known).stream().collect(Collectors.toMap(User::getId, u -> u));
        List<User> out = new ArrayList<>(known.stream().map(by::get).filter(Objects::nonNull).toList());
        newOne(e).filter(p -> p.getStatus() == ProfileStatus.VERIFIED).ifPresent(p -> out.add(Math.min(3, out.size()), p.getUser()));                // soon, so everybody sees them say yes
        return out;
    }
    private List<User> choose(Event e, Long first) {
        Random rnd = new Random(first);
        List<StudentProfile> pool = new ArrayList<>(profiles.findByStatus(ProfileStatus.VERIFIED).stream().filter(p -> Who.sample(p.getUser()) && !p.getUser().getEmail().startsWith("practice.") && EventZones.forZone(e.getZone(), collegeIndex.zoneOf(p.getCollege())))
                .sorted(Comparator.comparing(p -> p.getUser().getId())).toList());
        Collections.shuffle(pool, rnd);
        Map<Long, Integer> points = allocation.pointsByStudent();
        Map<String, List<StudentProfile>> byCollege = new LinkedHashMap<>();
        for (StudentProfile p : pool) byCollege.computeIfAbsent(Names.key(p.getCollege()), k -> new ArrayList<>()).add(p);
        List<List<StudentProfile>> big = new ArrayList<>(byCollege.values()); big.sort(Comparator.comparing((List<StudentProfile> l) -> -Math.min(3, l.size())));
        List<User> out = new ArrayList<>(); Set<String> names = new HashSet<>(); int round = 0;
        // three rounds through six colleges: somebody with points here and there, and every time another year
        for (int k = 0; k < 6 && out.size() < PEOPLE; k++) for (List<StudentProfile> college : big.subList(0, Math.min(6, big.size()))) {
            if (out.size() >= PEOPLE) break;
            boolean helped = (round++ % 3) == 0; Set<Integer> years = new HashSet<>(); for (StudentProfile p : college) if (out.contains(p.getUser())) years.add(p.getBatchStart());
            college.stream().filter(p -> !out.contains(p.getUser()) && !names.contains(first(p))).min(Comparator.comparing((StudentProfile p) -> years.contains(p.getBatchStart())).thenComparing(p -> (points.getOrDefault(p.getUser().getId(), 0) > 0) != helped))
                    .ifPresent(p -> { out.add(p.getUser()); names.add(first(p)); });
        }
        if (out.size() < PEOPLE) out.addAll(makeUp(e, first, PEOPLE - out.size()));
        Collections.shuffle(out, rnd);
        return out;
    }
    private static String first(StudentProfile p) { return p.getName() == null ? "" : p.getName().split(" ")[0]; }
    private static final String[] NAMES = {"Aarthi", "Bharath", "Charu", "Dinesh", "Elakkiya", "Farhan", "Gayathri", "Hari", "Indhu", "Jeeva", "Kavya", "Logesh", "Meena", "Naveen", "Oviya", "Prakash", "Revathi", "Santhosh"};
    private List<String> collegeNames(Event e) { List<String> l = colleges.findAll().stream().filter(c -> EventZones.forZone(e.getZone(), c.getZone())).map(College::getName).sorted().toList(); return l.isEmpty() ? List.of("Sample college") : l; }
    private StudentProfile make(String email, String name, String college, int joined, ProfileStatus status) {
        User u = users.save(new User(email)); StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName(name); p.setCollege(college); p.setDegree("B.E."); p.setBranch("Computer Science"); p.setBatchStart(joined); p.setBatchEnd(joined + 4); p.setStatus(status);
        return profiles.save(p);
    }
    /** No sample students in this zone: a few are made, marked as samples like all the others. */
    private List<User> makeUp(Event e, Long first, int n) {
        List<String> names = collegeNames(e); List<User> out = new ArrayList<>(); int year = Ist.today().getYear();
        for (int i = 0; i < n; i++) out.add(make("practice." + first + "." + i + Who.SAMPLE, NAMES[i % NAMES.length] + " " + (char) ('A' + (i * 7) % 26), names.get(i % names.size()), year - i % 3, ProfileStatus.VERIFIED).getUser());
        return out;
    }
    /** Somebody who has just signed up: the anchor of the college checks them before they can say yes. */
    private void newcomer(Event e) { List<String> l = collegeNames(e); make("practice." + e.getId() + ".new" + Who.SAMPLE, "Nila K", l.get((int) (e.getId() % l.size())), Ist.today().getYear(), ProfileStatus.PENDING); }
    private Optional<StudentProfile> newOne(Event e) { return users.findByEmail("practice." + runOf(e).get(0).getId() + ".new" + Who.SAMPLE).flatMap(profiles::findByUser); }

    // ---------------- the day ----------------

    /**
     * "I'm coming", one after the other. After two of them the first in the line cannot come, so everybody sees the next student
     * move up. It is the first one because a seat that was given back is no turn: with the most points their turn comes back
     * soon, and the run can end with "everybody had a turn".
     */
    private void answerComing(Event e, int n) {
        if (e.getStatus() != EventStatus.ALLOCATED) return;
        for (; n > 0; n--) {
            List<EventApplication> all = applications.findByEvent(e);
            boolean gaveBack = all.stream().anyMatch(a -> a.getStatus() == ApplicationStatus.WITHDRAWN);
            long sure = all.stream().filter(a -> a.isConfirmed() && Who.sample(a.getStudent())).count();
            List<EventApplication> open = all.stream().filter(a -> a.isAwaitingConfirm() && Who.sample(a.getStudent())).sorted(Comparator.comparing(EventApplication::getPriorityRank, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
            if (open.isEmpty()) return;
            if (!gaveBack && sure >= 2) eventService.respond(open.get(0).getStudent(), e.getId(), ApplicationResponse.DECLINED, null);
            else allocation.confirm(open.get(gaveBack || open.size() == 1 ? 0 : 1).getStudent(), e.getId());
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
        return seated.size() < 2 ? seated.stream().filter(u -> !here.contains(u.getId())).toList() : seated.subList(0, seated.size() - 1).stream().filter(u -> !here.contains(u.getId())).toList();
    }

    /** The next volunteering of the run: everybody says yes again and the seats are given at once, so everybody sees who goes now. */
    private Event again(User actor, Event last) {
        List<Event> run = runOf(last); last = run.get(run.size() - 1);
        if (last.getStatus() != EventStatus.COMPLETED && last.getStatus() != EventStatus.ALLOCATED) throw err(HttpStatus.CONFLICT, "Finish this one first");
        if (run.size() > 12) throw err(HttpStatus.CONFLICT, "That is enough for one run. Start a new one.");
        Event e = blank(actor, NEXT[(run.size() - 1) % NEXT.length], last.getVenue(), last.getCapacity(), 2 + 7 * run.size(), last.getPracticeFrom());
        e.setZone(last.getZone()); e.setCreatedBy(last.getCreatedBy()); e.setStatus(EventStatus.PUBLISHED); e = events.save(e);
        for (EventApplication a : applications.findByEvent(last)) {
            if (a.getStatus() == ApplicationStatus.WITHDRAWN && a.getPriorityRank() == null) continue;                                        // said no, or thought better of it
            EventApplication x = new EventApplication(); x.setEvent(e); x.setStudent(a.getStudent()); x.setResponse(ApplicationResponse.ACCEPTED); x.setEagerness(a.getEagerness()); x.setAutoJoined(!Who.sample(a.getStudent())); applications.save(x);
        }
        allocation.run(actor, e.getId());
        return e;
    }

    /** Everything the page shows, read again every two seconds: so only what is stored, nothing is worked out but the credits. */
    @Transactional(readOnly = true)
    public Map<String, Object> state(User actor, Long id) {
        Event e = mine(actor, id); List<Event> run = runOf(e); Event first = run.get(0); int round = run.stream().map(Event::getId).toList().indexOf(e.getId()) + 1;
        List<EventApplication> all = applications.findByEvent(e); Map<Long, Attendance> marks = new HashMap<>();
        for (Attendance a : attendanceRepo.findByEvent(e)) marks.put(a.getStudent().getId(), a);
        Set<User> people = new LinkedHashSet<>(); for (EventApplication a : all) people.add(a.getStudent()); for (Attendance a : marks.values()) people.add(a.getStudent());
        Map<Long, StudentProfile> who = new HashMap<>();
        if (!people.isEmpty()) for (StudentProfile p : profiles.findByUserIn(people)) who.put(p.getUser().getId(), p);
        boolean given = CreditService.SEATS_GIVEN.contains(e.getStatus()); Map<Long, CreditService.Account> before = Map.of(), now = Map.of();
        if (given && !who.isEmpty()) { Map<Long, Integer> points = allocation.pointsByStudent(); before = credits.at(e, who, points); now = credits.now(e.getPracticeFrom(), who, points); }
        List<Map<String, Object>> rows = new ArrayList<>(); Set<Long> listed = new HashSet<>(); int had = 0;
        for (EventApplication a : all) {
            boolean gaveBack = a.getStatus() == ApplicationStatus.WITHDRAWN && a.getPriorityRank() != null; Long sid = a.getStudent().getId();
            if (a.getResponse() != ApplicationResponse.ACCEPTED && !gaveBack) continue;
            Map<String, Object> m = person(a.getStudent(), who, marks.get(sid)); listed.add(sid);
            m.put("status", a.getStatus()); m.put("place", a.getPriorityRank()); m.put("why", SeatReason.read(a)); m.put("sure", a.isConfirmed()); m.put("gaveBack", gaveBack); m.put("at", a.getAppliedAt());
            if (given && now.containsKey(sid)) { var b = before.get(sid); var c = now.get(sid); m.put("before", b.credits()); m.put("rested", b.rest() != null); m.put("credits", c.credits()); m.put("rest", c.rest() != null); m.put("turns", c.seats()); if (c.seats() > 0) had++; }
            rows.add(m);
        }
        for (Attendance a : marks.values()) if (listed.add(a.getStudent().getId())) rows.add(person(a.getStudent(), who, a));                 // came without a seat
        rows.sort(Comparator.comparing((Map<String, Object> m) -> m.get("place") == null ? Integer.MAX_VALUE : (Integer) m.get("place")).thenComparing(m -> String.valueOf(m.get("at"))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", e.getId()); out.put("title", e.getTitle()); out.put("venue", e.getVenue()); out.put("zone", e.getZone()); out.put("status", e.getStatus()); out.put("startAt", e.getStartAt()); out.put("endAt", e.getEndAt()); out.put("applyDeadline", e.getApplyDeadline());
        out.put("capacity", e.getCapacity()); out.put("join", codes.practice(first.getId())); out.put("rows", rows); out.put("samples", PEOPLE); out.put("round", round); out.put("had", had);
        newOne(e).ifPresent(p -> out.put("newcomer", Map.of("name", p.getName(), "college", p.getCollege(), "batch", p.getBatchStart() + " to " + p.getBatchEnd(), "degree", p.getDegree() + " " + p.getBranch(), "checked", p.getStatus() == ProfileStatus.VERIFIED)));
        out.put("more", switch (e.getStatus()) {                                                             // are there sample students left for this step?
            case PUBLISHED -> all.stream().filter(a -> Who.sample(a.getStudent())).count() < PEOPLE + newOne(e).filter(p -> p.getStatus() == ProfileStatus.VERIFIED).map(p -> 1).orElse(0);
            case ALLOCATED -> all.stream().anyMatch(a -> a.isAwaitingConfirm() && Who.sample(a.getStudent()));
            case ONGOING -> !toCome(e).isEmpty();
            default -> false; });
        return out;
    }
    private static Map<String, Object> person(User u, Map<Long, StudentProfile> who, Attendance mark) {
        StudentProfile p = who.get(u.getId()); Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId()); m.put("name", p == null ? "Student" : p.getName()); m.put("college", p == null || Who.guest(u) ? "" : p.getCollege()); m.put("joined", p == null ? null : p.getBatchStart());
        m.put("phone", !Who.sample(u)); m.put("mark", mark == null ? null : mark.getStatus());                                          // phone: a person in this room
        return m;
    }

    private static final Map<Integer, TurnShow.Show> SHOWN = new java.util.concurrent.ConcurrentHashMap<>();
    /** 1,000 students and a few seats, one volunteering after the other (see TurnShow). */
    public static TurnShow.Show thousand(int seats) { return SHOWN.computeIfAbsent(Math.max(10, Math.min(seats, 200)), TurnShow::run); }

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

    /** Everything a practice run made is deleted: all its volunteering with answers, seats, marks and messages, and its guests. */
    @Transactional
    public void clear(Event any) {
        List<Event> run = runOf(any); Long first = run.get(0).getId();
        for (Event e : run) {
            attendanceRepo.deleteAll(attendanceRepo.findByEvent(e)); roles.deleteAll(roles.findByEvent(e)); instructions.deleteAll(instructions.findByEventOrderByIdAsc(e));
            applications.deleteAll(applications.findByEvent(e)); notifications.deleteAll(notifications.findByEventId(e.getId()));
        }
        List<User> made = new ArrayList<>(users.findByEmailStartingWithAndEmailEndingWith(first + "-", Who.GUEST)); made.addAll(users.findByEmailStartingWithAndEmailEndingWith("practice." + first + ".", Who.SAMPLE));
        for (User u : made) { availability.findByUser(u).ifPresent(availability::delete); notifications.deleteAll(notifications.findByUserIdOrderByIdDesc(u.getId())); profiles.findByUser(u).ifPresent(profiles::delete); }
        users.deleteAll(made); events.deleteAll(run); CAST.remove(first);
    }
    /** One that somebody forgot goes by itself after a few hours. */
    @Transactional
    public int clearOld() {
        int n = 0;
        for (List<Event> run : List.copyOf(runs())) if (over(run.get(0))) { clear(run.get(0)); n++; }
        if (n > 0) log.info("{} old practice runs deleted", n);
        return n;
    }
}
