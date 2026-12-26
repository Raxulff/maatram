package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Physical verification with many homes: one seat per home, each seated student sees only their own family. */
@SpringBootTest
@AutoConfigureMockMvc
class HomeVisitTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired JwtService jwt;
    @Autowired EventRepository events; @Autowired EventApplicationRepository apps; @Autowired AvailabilityRepository plans; @Autowired NotificationRepository notes; @Autowired CollegeRepository colleges; @Autowired AttendanceRepository marks;
    @Autowired org.maatram.service.AllocationService allocation; @Autowired org.maatram.service.EventAutomation automation; @Autowired org.maatram.service.AttendanceService attendance; @Autowired org.maatram.service.TurnService turns;

    private User user(Role r, boolean verified) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); u = users.save(u);
        if (verified) { StudentProfile p = new StudentProfile(); p.setUser(u); p.setName("S"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setStatus(ProfileStatus.VERIFIED); profiles.save(p); }
        return u;
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) { return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail())); }
    private String venueFor(User s, long id) throws Exception {
        String body = mvc.perform(as(get("/api/student/events"), s)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return body.replaceAll("(?s).*\\{\"id\":" + id + ",\"title\":\"[^\"]*\",\"description\":[^,]*,\"venue\":\"([^\"]*)\".*", "$1");
    }

    @Test
    void eachSeatedStudentGetsTheirOwnHome() throws Exception {
        User mod = user(Role.MODERATOR, false);
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        String res = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(
                "{\"title\":\"Physical verification\",\"venue\":\"Avadi area\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"startAt\":\"" + start + "\",\"capacity\":1,\"privateVisit\":true}"), mod))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));

        // three families in one drive -> three seats
        mvc.perform(as(put("/api/office/events/" + id + "/homes").contentType(MediaType.APPLICATION_JSON).content(
                "{\"homes\":[{\"family\":\"Kumar\",\"address\":\"12 Gandhi St, Avadi\",\"mapLink\":\"https://maps.google.com/?q=13.11,80.10\"},"
                + "{\"family\":\"Devi\",\"address\":\"4 Lake Rd, Ambattur\",\"mapLink\":\"https://maps.google.com/?q=13.11,80.16\"},"
                + "{\"family\":\"Rahim\",\"address\":\"9 Main Rd, Poonamallee\",\"mapLink\":\"https://maps.google.com/?q=13.05,80.10\"}]}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        mvc.perform(as(get("/api/office/events/" + id), mod)).andExpect(jsonPath("$.capacity").value(3));
        // changing something else later keeps a seat for every home
        mvc.perform(as(put("/api/office/events/" + id).contentType(MediaType.APPLICATION_JSON).content(
                "{\"title\":\"Physical verification\",\"description\":\"Bring your college ID\",\"venue\":\"Avadi area\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"startAt\":\"" + start + "\",\"capacity\":1,\"privateVisit\":true}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.capacity").value(3));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());

        List<User> students = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            User s = user(Role.STUDENT, true); students.add(s);
            mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\",\"eagerness\":\"HIGH\"}"), s)).andExpect(status().isOk());
        }
        // before seats are given nobody sees an address
        assertEquals("Address shared after you are assigned", venueFor(students.get(0), id));

        mvc.perform(as(post("/api/office/events/" + id + "/close-applications"), mod)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/events/" + id + "/run-allocation"), mod)).andExpect(status().isOk());

        // asked, but nobody has said "I'm coming": nobody sees an address
        List<User> asked = new ArrayList<>();
        for (User s : students) { String v = venueFor(s, id); if (v.equals("You see the address when you say you are coming")) asked.add(s); else assertEquals("Address shared after you are assigned", v); }
        assertEquals(3, asked.size());
        for (User s : asked) mvc.perform(as(post("/api/student/events/" + id + "/confirm"), s)).andExpect(status().isOk()).andExpect(jsonPath("$.address").value("SHOWN"));

        Set<String> seen = new HashSet<>(); int hidden = 0;
        for (User s : students) {
            String v = venueFor(s, id);
            if (v.endsWith("family, 12 Gandhi St, Avadi") || v.endsWith("family, 4 Lake Rd, Ambattur") || v.endsWith("family, 9 Main Rd, Poonamallee")) assertTrue(seen.add(v), "two students got the same home");
            else hidden++;
        }
        assertEquals(3, seen.size(), "every home has exactly one student");
        assertEquals(1, hidden, "the waitlisted student sees no address");
        mvc.perform(as(get("/api/office/events/" + id + "/homes"), mod)).andExpect(jsonPath("$[0].studentEmail").isNotEmpty())
                .andExpect(jsonPath("$[1].studentEmail").isNotEmpty()).andExpect(jsonPath("$[2].studentEmail").isNotEmpty());
        // homes cannot change once seats are given
        mvc.perform(as(put("/api/office/events/" + id + "/homes").contentType(MediaType.APPLICATION_JSON).content("{\"homes\":[{\"family\":\"X\",\"address\":\"Y\"}]}"), mod))
                .andExpect(status().isConflict());
    }

    // ---------------- fast ----------------

    private static final java.time.ZoneId IST = java.time.ZoneId.of("Asia/Kolkata");
    private static Instant ist(int day, int hour, int minute) { return java.time.LocalDate.of(2026, 12, day).atTime(hour, minute).atZone(IST).toInstant(); }
    @Test
    void anHourToAnswerButNeverAtNight() throws Exception {
        var by = org.maatram.service.HomeVisitService.class.getDeclaredMethod("answerBy", Instant.class); by.setAccessible(true);
        assertEquals(ist(25, 11, 5), by.invoke(null, ist(25, 10, 5))); assertEquals(ist(25, 21, 59), by.invoke(null, ist(25, 20, 59)));
        assertEquals(ist(26, 8, 0), by.invoke(null, ist(25, 21, 30))); assertEquals(ist(26, 8, 0), by.invoke(null, ist(26, 2, 0))); assertEquals(ist(26, 8, 30), by.invoke(null, ist(26, 7, 30)));
    }

    private String zone, college;
    private User near(String name, double km) {
        User u = user(Role.STUDENT, true); StudentProfile p = profiles.findByUser(u).orElseThrow(); p.setName(name); p.setCollege(college); p.setPhone("9000000001"); profiles.save(p);
        Availability a = new Availability(); a.setUser(u); a.setHomeArea("Home"); a.setHomeLat(13.0 + km / 111.2); a.setHomeLng(80.2); a.setTravelKm(50); plans.save(a);
        return u;
    }
    private Event visit(User lead, int inHours) {
        Event e = new Event(); e.setTitle("Physical verification"); e.setVenue("7 Secret Street, Avadi"); e.setLocationLink("https://maps.google.com/?q=13.0,80.2"); e.setVenueLat(13.0); e.setVenueLng(80.2); e.setPrivateVisit(true); e.setZone(zone);
        e.setCapacity(1); e.setBuffer(5); e.setCreatedBy(lead.getId()); e.setStatus(EventStatus.PUBLISHED); e.setStartAt(Instant.now().plus(inHours, ChronoUnit.HOURS)); e.setEndAt(e.getStartAt().plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(Instant.now().plus(1, ChronoUnit.HOURS));
        return events.save(e);
    }
    private void yes(Event e, User... who) throws Exception { for (User u : who) mvc.perform(as(post("/api/student/events/" + e.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\"}"), u)).andExpect(status().isOk()); }
    private EventApplication app(Event e, User u) { return apps.findByEventAndStudent(events.findById(e.getId()).orElseThrow(), u).orElseThrow(); }
    private String body(MockHttpServletRequestBuilder b, User u) throws Exception { return mvc.perform(as(b, u)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(); }

    @Test
    @SuppressWarnings("unchecked")
    void theNearestGoesAndSilencePassesItOnWithoutEverShowingTheAddress() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8); zone = "Zone " + key; college = "College " + key; colleges.save(new College(college, zone));
        User lead = user(Role.ZONE_INCHARGE, false); lead.setZone(zone); users.save(lead); User anchor = user(Role.ANCHOR, false); anchor.setCollege(college); users.save(anchor);
        User far = near("Far", 12), close = near("Close", 1), middle = near("Middle", 4);
        Event e = visit(lead, 60); yes(e, far, close, middle);
        assertFalse(body(get("/api/student/events"), close).contains("Secret"));
        allocation.run(lead, e.getId());
        // the nearest is asked, for an hour at most, and knows how far it is but not where
        assertTrue(app(e, close).isAwaitingConfirm()); assertEquals(ApplicationStatus.WAITLISTED, app(e, middle).getStatus());
        assertTrue(app(e, close).getConfirmBy().isBefore(Instant.now().plus(11, ChronoUnit.HOURS)));
        mvc.perform(as(get("/api/student/events"), close)).andExpect(jsonPath("$[0].address").value("ASKED")).andExpect(jsonPath("$[0].distanceKm").value(org.hamcrest.Matchers.closeTo(1, .1))).andExpect(jsonPath("$[0].why.by").value("NEAR"));
        for (User u : List.of(close, middle, far)) { assertFalse(body(get("/api/student/events"), u).contains("Secret")); assertFalse(body(get("/api/student/today"), u).contains("Secret")); }
        assertFalse(body(get("/api/office/home"), anchor).contains("Secret"), "an anchor never sees it either"); assertFalse(body(get("/api/office/home"), lead).contains("Secret"));
        assertTrue(notes.findByUserIdOrderByIdDesc(close.getId()).get(0).getMessage().startsWith("A family near you needs a visit: Physical verification, "));

        // no answer: half an hour before the time is over there is a reminder, then the next nearest is asked, and nobody has to do anything
        EventApplication a = app(e, close); a.setConfirmBy(Instant.now().plus(20, ChronoUnit.MINUTES)); apps.save(a); automation.remindToConfirm();
        assertEquals("CONFIRM_REMINDER", notes.findByUserIdOrderByIdDesc(close.getId()).get(0).getType());
        a = app(e, close); a.setConfirmBy(Instant.now().minusSeconds(1)); apps.save(a); assertTrue(automation.releaseUnconfirmed() >= 1);
        assertEquals(ApplicationStatus.WITHDRAWN, app(e, close).getStatus()); assertTrue(app(e, middle).isAwaitingConfirm());
        assertFalse(body(get("/api/student/events"), close).contains("Secret"), "whoever did not answer has never seen it");
        mvc.perform(as(get("/api/student/events"), close)).andExpect(jsonPath("$[0].released").value(true)); mvc.perform(as(get("/api/student/events"), middle)).andExpect(jsonPath("$[0].released").value(false));
        // the in-charge sees everybody who was asked, with the number to call, and does not have to wait
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/applications"), lead)).andExpect(jsonPath("$[?(@.name=='Close')].releasedAt").isNotEmpty()).andExpect(jsonPath("$[?(@.name=='Middle')].phone").value("9000000001"));
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/pass-on"), lead)).andExpect(status().isOk()).andExpect(jsonPath("$.passed").value(1));
        assertTrue(app(e, far).isAwaitingConfirm()); assertFalse(body(get("/api/student/events"), middle).contains("Secret"));

        // "I'm coming": now, and only now, the address; in the message of the day before it is not
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/confirm"), far)).andExpect(status().isOk()).andExpect(jsonPath("$.venue").value("7 Secret Street, Avadi")).andExpect(jsonPath("$.locationLink").isNotEmpty());
        Event now = events.findById(e.getId()).orElseThrow(); now.setStartAt(Instant.now().plus(5, ChronoUnit.HOURS)); now.setEndAt(now.getStartAt().plus(2, ChronoUnit.HOURS)); events.save(now); automation.dayBefore();
        String day = notes.findByUserIdOrderByIdDesc(far.getId()).get(0).getMessage(); assertFalse(day.contains("Secret")); assertTrue(day.contains("The address is in the app, only for you"), day);
        // done: the student says so, the in-charge taps once, and the address is gone from the phone
        now.setStartAt(Instant.now().minus(1, ChronoUnit.HOURS)); now.setEndAt(Instant.now().plus(1, ChronoUnit.HOURS)); events.save(now); attendance.open(lead, e.getId());
        assertTrue(body(get("/api/student/today"), far).contains("Secret"));
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/said-there"), far)).andExpect(status().isOk());
        assertTrue(notes.findByUserIdOrderByIdDesc(lead.getId()).get(0).getMessage().startsWith("Far says the visit is done: "));
        attendance.manual(lead, e.getId(), far.getId(), null, AttendanceStatus.PRESENT, null, null); attendance.complete(lead, e.getId());
        mvc.perform(as(get("/api/student/events"), far)).andExpect(jsonPath("$[0].address").value("GONE")); assertFalse(body(get("/api/student/events"), far).contains("Secret"));
        assertFalse(body(get("/api/student/today"), far).contains("Secret")); assertEquals(1, turns.book(far).get("count"), "a home visit counts like any other"); assertEquals(15, turns.book(far).get("points"));
        assertEquals("Home visit", ((List<java.util.Map<String, Object>>) turns.book(far).get("lines")).get(0).get("title"));

        // the next visit: whoever did the last one stands behind the others, also when they live nearer
        Event next = visit(lead, 80); yes(next, far, middle); EventApplication m = app(next, middle); allocation.run(lead, next.getId());
        assertEquals(m.getId(), apps.findByEvent(events.findById(next.getId()).orElseThrow()).stream().filter(x -> x.getStatus() == ApplicationStatus.SELECTED).findFirst().orElseThrow().getId());
        // nobody left: the in-charge hears about it at once
        for (User u : List.of(middle, far)) { EventApplication x = app(next, u); assertTrue(x.isAwaitingConfirm()); x.setConfirmBy(Instant.now().minusSeconds(1)); apps.save(x); automation.releaseUnconfirmed(); }
        assertTrue(notes.findByUserIdOrderByIdDesc(lead.getId()).get(0).getMessage().startsWith("Nobody has taken Physical verification yet"));
    }
}
