package org.maatram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.AttendanceCodes;
import org.maatram.service.EventAutomation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Attendance must be easy: every way to become present, and everything that can go wrong at a venue. */
@SpringBootTest
@AutoConfigureMockMvc
class CheckInTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired NotificationRepository notifications;
    @Autowired JwtService jwt;
    @Autowired AttendanceCodes codes;
    @Autowired EventAutomation automation;
    private final ObjectMapper json = new ObjectMapper();

    private User official(Role r, String zone) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); u.setZone(zone); return users.save(u); }
    private User student(String name, String phone) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        StudentProfile p = new StudentProfile(); p.setUser(u); p.setName(name); p.setCollege("Lake College"); p.setBranch("CSE"); p.setDegree("B.E."); p.setYear(2);
        p.setStatus(ProfileStatus.VERIFIED); p.setPhone(phone); profiles.save(p); return u;
    }
    private Event event(EventStatus st, int startsInMinutes) {
        Event e = new Event(); e.setTitle("Palm seed plantation"); e.setVenue("Lake bund"); e.setZone("Zone 9"); e.setCapacity(5); e.setBuffer(2);
        e.setStartAt(Instant.now().plus(startsInMinutes, ChronoUnit.MINUTES)); e.setEndAt(e.getStartAt().plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(e.getStartAt().minus(1, ChronoUnit.DAYS)); e.setStatus(st);
        return events.save(e);
    }
    private EventApplication seat(Event e, User s, ApplicationStatus st) {
        EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(s); a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(st); return apps.save(a);
    }
    private record Answer(int status, JsonNode body) { String text(String k) { return body.path(k).asText(); } }
    private Answer call(MockHttpServletRequestBuilder b, User u, String body) throws Exception {
        if (u != null) b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        var r = mvc.perform(b).andReturn().getResponse(); String t = r.getContentAsString();
        if (t.isBlank()) t = json.writeValueAsString(Map.of("message", String.valueOf(r.getErrorMessage())));      // a refusal: its words travel separately here
        return new Answer(r.getStatus(), json.readTree(t));
    }
    private Answer checkIn(User s, String body) throws Exception { return call(post("/api/student/check-in"), s, body); }
    private Answer live(User u, Event e) throws Exception { return call(get("/api/staff/events/" + e.getId() + "/attendance/live?codes=true"), u, null); }
    private Answer mark(User u, Event e, User s, String status) throws Exception {
        return call(post("/api/staff/events/" + e.getId() + "/attendance/manual"), u, "{\"studentId\":" + s.getId() + ",\"status\":" + (status == null ? "null" : "\"" + status + "\"") + "}");
    }
    private Answer scan(User u, Event e, String token, Long at) throws Exception {
        return call(post("/api/staff/events/" + e.getId() + "/attendance/scan"), u, "{\"token\":\"" + token + "\"" + (at == null ? "" : ",\"scannedAt\":" + at) + "}");
    }
    private JsonNode row(User u, Event e, User s) throws Exception {
        for (JsonNode r : call(get("/api/staff/events/" + e.getId() + "/attendance"), u, null).body()) if (r.path("studentId").asLong() == s.getId()) return r;
        return null;
    }
    private AttendanceStatus status(Event e, User s) { return attendance.findByEventAndStudent(e, s).map(Attendance::getStatus).orElse(null); }
    private static long venueSlot() { return System.currentTimeMillis() / AttendanceCodes.VENUE_STEP; }
    private static long ownSlot() { return System.currentTimeMillis() / AttendanceCodes.OWN_STEP; }

    @Test
    void theStudentScansTheQrAtTheVenueAndIsPresent() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), other = official(Role.ZONE_INCHARGE, "Zone 3"), a = student("Anu", "9000000001"), b = student("Bala", "9000000002");
        Event e = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED); seat(e, b, ApplicationStatus.SELECTED);
        assertEquals(403, live(other, e).status()); assertEquals(403, live(a, e).status());        // only the people who run it get the QR
        JsonNode qr = live(lead, e).body().path("codes");
        assertEquals(90, qr.path("list").size());                                                  // half an hour of codes: the screen keeps working when the internet drops
        String link = "https://maatram-ecru.vercel.app/c/" + qr.path("list").get(0).asText();
        Answer r = checkIn(a, "{\"code\":\"" + link + "\"}");
        assertEquals(200, r.status()); assertEquals("PRESENT", r.text("result")); assertEquals("Anu", r.text("name")); assertEquals("Palm seed plantation", r.text("title"));
        assertEquals("ALREADY", checkIn(a, "{\"code\":\"" + link.toUpperCase() + "\"}").text("result"));    // twice is fine
        assertEquals(AttendanceStatus.PRESENT, status(e, a)); assertNull(status(e, b));
        JsonNode l = live(lead, e).body();
        assertEquals(1, l.path("present").asInt()); assertEquals(2, l.path("seats").asInt()); assertEquals("Anu", l.path("latest").get(0).path("name").asText());
        assertTrue(row(lead, e, a).path("self").asBoolean());
    }

    @Test
    void oldForgedAndWrongCodesAreExplained() throws Exception {
        User a = student("Anu", "9000000001"); Event e = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED);
        assertEquals(200, checkIn(a, "{\"code\":\"" + codes.venue(e.getId(), venueSlot() - 5) + "\"}").status());      // slow phone: 100 seconds old still works
        attendance.deleteAll(attendance.findByEvent(e));
        Answer old = checkIn(a, "{\"code\":\"" + codes.venue(e.getId(), venueSlot() - 7) + "\"}");                      // a photo sent to a friend
        assertEquals(410, old.status()); assertTrue(old.text("message").contains("Point your phone at it again"));
        String good = codes.venue(e.getId(), venueSlot());
        assertEquals(400, checkIn(a, "{\"code\":\"" + good.substring(0, good.length() - 1) + (good.endsWith("a") ? "b" : "a") + "\"}").status());
        assertEquals(400, checkIn(a, "{\"code\":\"https://example.com\"}").status());
        assertTrue(checkIn(a, "{\"code\":\"" + codes.own(e.getId(), a.getId(), ownSlot()) + "\"}").text("message").contains("Scan the one the in-charge shows"));
        assertNull(status(e, a));
        // not open yet, and already finished
        Event later = event(EventStatus.ALLOCATED, 300); seat(later, a, ApplicationStatus.SELECTED);
        assertEquals("Attendance is not open yet", checkIn(a, "{\"code\":\"" + codes.venue(later.getId(), venueSlot()) + "\"}").text("message"));
        Event over = event(EventStatus.COMPLETED, -300); seat(over, a, ApplicationStatus.SELECTED);
        assertTrue(checkIn(a, "{\"code\":\"" + codes.venue(over.getId(), venueSlot()) + "\"}").text("message").contains("already finished"));
    }

    @Test
    void fourDigitsWorkWithoutACamera() throws Exception {
        User a = student("Anu", "9000000001"), guess = student("Guess", "9000000003"); Event e = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED); seat(e, guess, ApplicationStatus.SELECTED);
        long slot = System.currentTimeMillis() / AttendanceCodes.DIGITS_STEP; String now = codes.digits(e.getId(), slot), before = codes.digits(e.getId(), slot - 1);
        assertEquals(4, now.length());
        assertEquals("PRESENT", checkIn(a, "{\"eventId\":" + e.getId() + ",\"digits\":\"" + before.substring(0, 2) + " " + before.substring(2) + "\"}").text("result"));   // still typing the last ones
        String wrong = "0000"; for (int i = 0; wrong.equals(now) || wrong.equals(before); i++) wrong = String.format("%04d", i);
        for (int i = 0; i < 8; i++) assertEquals(400, checkIn(guess, "{\"eventId\":" + e.getId() + ",\"digits\":\"" + wrong + "\"}").status());
        Answer stop = checkIn(guess, "{\"eventId\":" + e.getId() + ",\"digits\":\"" + now + "\"}");
        assertEquals(429, stop.status()); assertTrue(stop.text("message").contains("Show your own QR"));
        assertEquals("PRESENT", checkIn(guess, "{\"code\":\"" + codes.venue(e.getId(), venueSlot()) + "\"}").text("result"));                 // the QR itself still works
    }

    @Test
    void signingInSlowlyMakesNobodyLate() throws Exception {
        User a = student("Anu", "9000000001"); Event e = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED);
        Answer h = call(post("/api/check-in/hold"), null, "{\"code\":\"" + codes.venue(e.getId(), venueSlot()) + "\"}");        // not signed in
        assertEquals(200, h.status()); assertEquals("Palm seed plantation", h.text("title"));
        assertEquals(410, call(post("/api/check-in/hold"), null, "{\"code\":\"" + codes.venue(e.getId(), venueSlot() - 9) + "\"}").status());
        String late = codes.hold(e.getId(), System.currentTimeMillis() - AttendanceCodes.HOLD_VALID - 1000), forged = h.text("hold").replaceFirst("hold-[a-z0-9]+-", "hold-zz-");
        assertEquals(410, checkIn(a, "{\"hold\":\"" + late + "\"}").status()); assertEquals(410, checkIn(a, "{\"hold\":\"" + forged + "\"}").status());
        assertEquals("PRESENT", checkIn(a, "{\"hold\":\"" + h.text("hold") + "\"}").text("result"));
        assertEquals(401, checkIn(null, "{\"hold\":\"" + h.text("hold") + "\"}").status());
    }

    @Test
    void someoneWithoutAPlaceAsksAndIsAddedWithOneTap() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), waiting = student("Waiting Wasim", "9000000004"), friend = student("Friend Farah", "9876501234"), far = student("Someone Else", "9111111111");
        Event e = event(EventStatus.ONGOING, 5); seat(e, waiting, ApplicationStatus.WAITLISTED);
        String code = "{\"code\":\"" + codes.venue(e.getId(), venueSlot()) + "\"}";
        assertEquals("ASKED", checkIn(waiting, code).text("result")); assertEquals("ASKED", checkIn(friend, code).text("result")); assertNull(status(e, waiting));
        assertEquals(2, live(lead, e).body().path("asks").size());
        assertEquals(200, mark(lead, e, waiting, "PRESENT").status());
        assertEquals(200, call(delete("/api/staff/events/" + e.getId() + "/attendance/asks/" + friend.getId()), lead, null).status());
        assertEquals(0, live(lead, e).body().path("asks").size());
        assertEquals("ALREADY", checkIn(waiting, code).text("result"));                             // their phone now says present
        // or the in-charge finds them by name or number
        JsonNode found = call(get("/api/staff/events/" + e.getId() + "/attendance/find").param("q", "501234"), lead, null).body();
        assertEquals(1, found.size()); assertEquals("Friend Farah", found.get(0).path("name").asText()); assertEquals("1234", found.get(0).path("phoneEnd").asText());
        assertEquals(0, call(get("/api/staff/events/" + e.getId() + "/attendance/find").param("q", "waiting"), lead, null).body().size());   // already here
        assertEquals(0, call(get("/api/staff/events/" + e.getId() + "/attendance/find").param("q", "so"), lead, null).body().size());        // too short
        assertEquals(403, call(get("/api/staff/events/" + e.getId() + "/attendance/find").param("q", "friend"), far, null).status());
        // a slip of the finger on someone without a place never becomes a no-show
        assertEquals(200, mark(lead, e, friend, "PRESENT").status()); assertEquals(200, mark(lead, e, friend, "ABSENT").status());
        assertNull(status(e, friend)); assertNull(row(lead, e, friend));
    }

    @Test
    void theStudentsOwnQrWorksWithoutInternet() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), a = student("Anu", "9000000001"), b = student("Bala", "9000000002"), out = student("Out", "9000000005");
        Event e = event(EventStatus.ONGOING, 5), other = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED); seat(e, b, ApplicationStatus.SELECTED);
        JsonNode qr = call(get("/api/student/events/" + e.getId() + "/qr"), a, null).body();
        assertEquals(codes.ownKey(e.getId(), a.getId()), qr.path("key").asText()); assertEquals(codes.own(e.getId(), a.getId(), ownSlot()), qr.path("token").asText());
        assertEquals(403, call(get("/api/student/events/" + e.getId() + "/qr"), out, null).status());
        String mine = codes.own(e.getId(), a.getId(), ownSlot());
        assertEquals("PRESENT", scan(lead, e, mine, null).text("result")); assertEquals("ALREADY", scan(lead, e, mine, null).text("result"));
        assertEquals(410, scan(lead, e, codes.own(e.getId(), b.getId(), ownSlot() - 5), null).status());
        assertTrue(scan(lead, other, codes.own(e.getId(), b.getId(), ownSlot()), null).text("message").contains("different volunteering"));
        assertTrue(scan(lead, e, codes.venue(e.getId(), venueSlot()), null).text("message").contains("QR for students to scan"));
        // the in-charge had no internet: the scan of an hour ago is sent now, even after the volunteering was finished
        long hourAgo = System.currentTimeMillis() - 3_600_000;
        Event done = events.findById(e.getId()).orElseThrow(); done.setStatus(EventStatus.COMPLETED); events.save(done);
        assertEquals(409, scan(lead, e, codes.own(e.getId(), b.getId(), hourAgo / AttendanceCodes.OWN_STEP), null).status());
        assertEquals("PRESENT", scan(lead, e, codes.own(e.getId(), b.getId(), hourAgo / AttendanceCodes.OWN_STEP), hourAgo).text("result"));
        assertEquals(AttendanceStatus.PRESENT, status(e, b));
    }

    @Test
    void twoPhonesAtTheSameMoment() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), a = student("Anu", "9000000001"); Event e = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED);
        ExecutorService pool = Executors.newFixedThreadPool(6); CountDownLatch go = new CountDownLatch(1); List<Future<Integer>> all = new ArrayList<>();
        for (int i = 0; i < 6; i++) { int k = i; all.add(pool.submit(() -> { go.await(); return (k % 2 == 0 ? checkIn(a, "{\"code\":\"" + codes.venue(e.getId(), venueSlot()) + "\"}") : mark(lead, e, a, "PRESENT")).status(); })); }
        go.countDown(); for (var f : all) assertEquals(200, f.get()); pool.shutdown();
        assertEquals(1, attendance.findByEvent(e).size());
    }

    @Test
    void aMarkCanBeTakenAwayAgain() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), a = student("Anu", "9000000001"); Event e = event(EventStatus.ONGOING, 5); seat(e, a, ApplicationStatus.SELECTED);
        assertEquals("ABSENT", mark(lead, e, a, "ABSENT").text("status")); assertEquals(AttendanceStatus.ABSENT, status(e, a));
        assertEquals(200, mark(lead, e, a, null).status()); assertNull(status(e, a));
        mark(lead, e, a, "ABSENT");                                                                                              // marked too early: the student arrives and scans
        assertEquals("PRESENT", checkIn(a, "{\"code\":\"" + codes.venue(e.getId(), venueSlot()) + "\"}").text("result"));
        assertEquals("9000000001", row(lead, e, a).path("phone").asText());
    }

    @Test
    void oneTapMarksEverybodyWhoIsLeftAndALateTapKeepsItsTime() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), a = student("Anu", "9000000001"), b = student("Bala", "9000000002"), c = student("Chitra", "9000000003"), wait = student("Wait", "9000000004");
        Event e = event(EventStatus.ONGOING, 5); for (User s : List.of(a, b, c)) seat(e, s, ApplicationStatus.SELECTED); seat(e, wait, ApplicationStatus.WAITLISTED);
        long tapped = System.currentTimeMillis() - 1_800_000;                                        // half an hour ago, without internet
        assertEquals(200, call(post("/api/staff/events/" + e.getId() + "/attendance/manual"), lead, "{\"studentId\":" + a.getId() + ",\"status\":\"PRESENT\",\"at\":" + tapped + "}").status());
        assertEquals(tapped, attendance.findByEventAndStudent(e, a).orElseThrow().getCheckInAt().toEpochMilli());
        mark(lead, e, b, "ABSENT");
        assertEquals(403, call(post("/api/staff/events/" + e.getId() + "/attendance/rest"), a, "{\"status\":\"PRESENT\"}").status());
        assertEquals(1, call(post("/api/staff/events/" + e.getId() + "/attendance/rest"), lead, "{\"status\":\"PRESENT\"}").body().path("marked").asInt());
        assertEquals(AttendanceStatus.PRESENT, status(e, c)); assertEquals(AttendanceStatus.ABSENT, status(e, b)); assertNull(status(e, wait));
    }

    @Test
    void nobodyIsCalledAbsentWhenAttendanceWasNotTaken() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), a = student("Anu", "9000000001"), b = student("Bala", "9000000002");
        Event none = event(EventStatus.ONGOING, -400), some = event(EventStatus.ONGOING, -400);
        for (Event e : List.of(none, some)) { seat(e, a, ApplicationStatus.SELECTED); seat(e, b, ApplicationStatus.SELECTED); }
        mark(lead, some, a, "PRESENT");
        automation.autoComplete();
        assertEquals(EventStatus.COMPLETED, events.findById(none.getId()).orElseThrow().getStatus());
        assertTrue(attendance.findByEvent(none).isEmpty());                                                                    // nobody pays for it
        assertTrue(notifications.findByUserIdOrderByIdDesc(lead.getId()).stream().anyMatch(n -> n.getEventId().equals(none.getId()) && n.getMessage().startsWith("Attendance was not taken")));
        assertEquals(AttendanceStatus.PRESENT, status(some, a)); assertEquals(AttendanceStatus.ABSENT, status(some, b));
        // "I was there": the in-charge is told once and corrects it with one tap
        assertEquals(200, call(post("/api/student/events/" + some.getId() + "/said-there"), b, null).status()); call(post("/api/student/events/" + some.getId() + "/said-there"), b, null);
        assertEquals(1, notifications.findByUserIdOrderByIdDesc(lead.getId()).stream().filter(n -> n.getType().equals("SAID_THERE")).count());
        assertTrue(row(lead, some, b).path("saidThere").asBoolean());
        assertEquals(200, mark(lead, some, b, "PRESENT").status());
        assertTrue(call(post("/api/student/events/" + some.getId() + "/said-there"), b, null).body().path("present").asBoolean());
        assertEquals(200, mark(lead, none, a, "PRESENT").status());                                                            // marking later still works
    }

    @Test
    void theStudentSeesTodaysVolunteeringWithTheirOwnQr() throws Exception {
        User a = student("Anu", "9000000001");
        Event open = event(EventStatus.ONGOING, 5), next = event(EventStatus.ALLOCATED, 3 * 24 * 60), done = event(EventStatus.COMPLETED, -300), old = event(EventStatus.COMPLETED, -5 * 24 * 60), wait = event(EventStatus.ONGOING, 5);
        for (Event e : List.of(open, next, done, old)) seat(e, a, ApplicationStatus.SELECTED); seat(wait, a, ApplicationStatus.WAITLISTED);
        JsonNode items = call(get("/api/student/today"), a, null).body().path("items"); List<Long> ids = new ArrayList<>(); items.forEach(i -> ids.add(i.path("id").asLong()));
        assertEquals(List.of(done.getId(), open.getId()), ids);
        assertTrue(items.get(0).path("qr").isMissingNode()); assertEquals(codes.ownKey(open.getId(), a.getId()), items.get(1).path("qr").path("key").asText());
        checkIn(a, "{\"code\":\"" + codes.venue(open.getId(), venueSlot()) + "\"}");
        JsonNode now = call(get("/api/student/today"), a, null).body().path("items").get(1);
        assertEquals("PRESENT", now.path("mark").asText()); assertTrue(now.path("qr").isMissingNode()); assertFalse(now.path("at").isNull());
    }

    @Test
    void aFarAwayPhoneIsShownToTheInchargeOnly() throws Exception {
        User lead = official(Role.ZONE_INCHARGE, "Zone 9"), near = student("Near", "9000000001"), far = student("Far", "9000000002");
        Event e = event(EventStatus.ONGOING, 5); e.setVenueLat(13.0827); e.setVenueLng(80.2707); e = events.save(e); seat(e, near, ApplicationStatus.SELECTED); seat(e, far, ApplicationStatus.SELECTED);
        String code = codes.venue(e.getId(), venueSlot());
        assertEquals("PRESENT", checkIn(near, "{\"code\":\"" + code + "\",\"lat\":13.09,\"lng\":80.28}").text("result"));
        Answer r = checkIn(far, "{\"code\":\"" + code + "\",\"lat\":13.35,\"lng\":80.0}"); assertEquals("PRESENT", r.text("result")); assertTrue(r.body().path("farKm").isMissingNode());
        assertTrue(row(lead, e, near).path("farKm").isNull()); assertTrue(row(lead, e, far).path("farKm").asInt() > 30);
    }

    @Test
    void aStudentsOwnPhoneStaysSignedIn() throws Exception {
        String pass = "a-test-password", hash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(pass);
        User s = student("Anu", "9000000001"), lead = official(Role.ZONE_INCHARGE, "Zone 9"); s.setPasswordHash(hash); lead.setPasswordHash(hash); users.save(s); users.save(lead);
        for (boolean phone : new boolean[]{true, false}) for (User u : List.of(s, lead)) {
            var b = post("/api/auth/login"); if (phone) b.header("X-Own-Phone", "1");
            Answer r = call(b, null, "{\"email\":\"" + u.getEmail() + "\",\"password\":\"" + pass + "\",\"portal\":\"" + (u == s ? "STUDENT" : "ADMIN") + "\"}");
            assertEquals(200, r.status());
            long days = ChronoUnit.HOURS.between(Instant.now(), jwt.verify(r.text("token")).getExpiresAtAsInstant());
            assertEquals(phone && u == s ? 30 * 24 - 1 : 7, days);
        }
        // a new password ends the older sign-ins
        String old = jwt.createToken(s.getId(), s.getEmail(), JwtService.OWN_PHONE);
        User u = users.findById(s.getId()).orElseThrow(); u.setSignInsFrom(Instant.now().plusSeconds(3)); users.save(u);
        assertEquals(401, mvc.perform(get("/api/me").header("Authorization", "Bearer " + old)).andReturn().getResponse().getStatus());
        u.setSignInsFrom(Instant.now().minusSeconds(3)); users.save(u);
        assertEquals(200, mvc.perform(get("/api/me").header("Authorization", "Bearer " + old)).andReturn().getResponse().getStatus());
    }
}
