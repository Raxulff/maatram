package org.maatram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.*;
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

/** Small things that went wrong for real people: closed by mistake, a profile sent back, old pop-ups, wrong counts. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:everyday;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class EverydayFixesTest {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JwtService jwt;
    @Autowired UserRepository users; @Autowired StudentProfileRepository profiles; @Autowired CollegeRepository colleges; @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps; @Autowired NotificationRepository notes; @Autowired ContributionRepository contributions;
    @Autowired AllocationService allocation; @Autowired AttendanceService attendance; @Autowired AccountService accounts;

    private String zone, college; private User office, lead, anchor;
    @BeforeEach
    void ownZone() {
        String id = UUID.randomUUID().toString().substring(0, 8); zone = "Zone " + id; college = "College " + id;
        colleges.save(new College(college, zone));
        office = official(Role.MODERATOR); lead = official(Role.ZONE_INCHARGE); lead.setZone(zone); users.save(lead); anchor = official(Role.ANCHOR); anchor.setCollege(college); users.save(anchor);
    }
    private User official(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private User student(String name, ProfileStatus st) {
        User u = users.save(new User(UUID.randomUUID() + "@t.local"));
        StudentProfile p = new StudentProfile(); p.setUser(u); p.setName(name); p.setCollege(college); p.setBranch("CSE"); p.setDegree("B.E."); p.setBatchStart(2024); p.setBatchEnd(2028); p.setPhone("9000000001"); p.setStatus(st); profiles.save(p);
        return u;
    }
    private Event event(String title, EventStatus st, long startInHours, int seats) {
        Event e = new Event(); Instant s = Instant.now().plus(startInHours, ChronoUnit.HOURS);
        e.setTitle(title); e.setVenue("Lake"); e.setZone(zone); e.setCapacity(seats); e.setBuffer(2); e.setStatus(st); e.setStartAt(s); e.setEndAt(s.plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(s.minus(1, ChronoUnit.HOURS));
        return events.save(e);
    }
    private EventApplication yes(Event e, User s) { EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(s); a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(ApplicationStatus.APPLIED); return apps.save(a); }
    private record Answer(int status, JsonNode body) {}
    private Answer call(MockHttpServletRequestBuilder b, User u, String body) throws Exception {
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        var r = mvc.perform(b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()))).andReturn().getResponse();
        String t = r.getContentAsString(); return new Answer(r.getStatus(), t.isBlank() ? null : json.readTree(t));
    }

    @Test
    void closedByMistakeCanBeOpenedAgain() throws Exception {
        User first = student("Asha", ProfileStatus.VERIFIED), second = student("Banu", ProfileStatus.VERIFIED);
        Event e = event("Palm seed plantation", EventStatus.PUBLISHED, 50, 10); yes(e, first);
        assertEquals(200, call(post("/api/office/events/" + e.getId() + "/close-applications"), lead, null).status());
        assertEquals(409, call(post("/api/student/events/" + e.getId() + "/respond"), second, "{\"response\":\"ACCEPTED\"}").status());
        Answer again = call(post("/api/office/events/" + e.getId() + "/reopen"), lead, "{}");
        assertEquals(200, again.status()); assertEquals("PUBLISHED", again.body().get("status").asText());
        Event now = events.findById(e.getId()).orElseThrow();
        assertTrue(now.getApplyDeadline().isAfter(Instant.now().plus(3, ChronoUnit.HOURS)) && !now.getApplyDeadline().isAfter(now.getStartAt()));
        assertEquals(200, call(post("/api/student/events/" + e.getId() + "/respond"), second, "{\"response\":\"ACCEPTED\"}").status());
        assertEquals(2, apps.countByEventAndResponse(now, ApplicationResponse.ACCEPTED));                                        // the first yes is still there
        assertTrue(notes.findByUserIdOrderByIdDesc(first.getId()).stream().noneMatch(n -> n.getMessage().startsWith("Open again")));     // answered already: not asked again
        assertTrue(notes.findByUserIdOrderByIdDesc(second.getId()).stream().anyMatch(n -> n.getMessage().startsWith("Open again: Palm seed plantation")));
        assertEquals(409, call(post("/api/office/events/" + e.getId() + "/reopen"), lead, null).status());                      // open already
        User other = official(Role.ZONE_INCHARGE); other.setZone("Zone elsewhere"); users.save(other);
        assertEquals(404, call(post("/api/office/events/" + e.getId() + "/reopen"), other, null).status());
        Event gone = event("Over", EventStatus.APPLICATIONS_CLOSED, -30, 5);
        assertEquals(409, call(post("/api/office/events/" + gone.getId() + "/reopen"), lead, null).status());
        Event late = event("Soon", EventStatus.APPLICATIONS_CLOSED, 4, 5);
        assertEquals(400, call(post("/api/office/events/" + late.getId() + "/reopen"), lead, "{\"until\":\"" + Instant.now().plus(9, ChronoUnit.HOURS) + "\"}").status());      // after the start
    }

    @Test
    void aDayThatIsOverIsNotComingUp() throws Exception {
        event("Tele verification", EventStatus.APPLICATIONS_CLOSED, -480, 15); event("Never published", EventStatus.PUBLISHED, -30, 5);
        event("Palm seed plantation", EventStatus.APPLICATIONS_CLOSED, 48, 10);
        JsonNode home = call(get("/api/office/home"), lead, null).body();
        assertEquals(1, home.get("upcomingEvents").size()); assertEquals("Palm seed plantation", home.get("upcomingEvents").get(0).get("title").asText());
        assertEquals(0, home.get("activeEvents").asInt());
    }

    @Test
    void aProfileThatWasSentBackCanBeCorrected() throws Exception {
        User s = student("Kavi", ProfileStatus.PENDING); Long id = profiles.findByUser(s).orElseThrow().getId();
        String better = "{\"name\":\"Kaviya R\",\"college\":\"" + college + "\",\"branch\":\"ECE\",\"degree\":\"B.E.\",\"batchStart\":2025,\"phone\":\"9876543210\"}";
        assertEquals(403, call(put("/api/student/profile"), s, better).status());                                               // while it waits nothing changes behind the anchor's back
        assertEquals(200, call(post("/api/moderator/profiles/" + id + "/reject"), anchor, "{\"reason\":\"Wrong branch\"}").status());
        assertEquals("Wrong branch", call(get("/api/student/profile"), s, null).body().get("rejectReason").asText());
        assertEquals(200, call(put("/api/student/profile"), s, better).status());
        StudentProfile p = profiles.findByUser(s).orElseThrow();
        assertEquals(ProfileStatus.PENDING, p.getStatus()); assertEquals("Kaviya R", p.getName()); assertEquals("ECE", p.getBranch()); assertEquals(2029, p.getBatchEnd()); assertNull(p.getRejectReason());
        assertTrue(call(get("/api/moderator/profiles/pending"), anchor, null).body().toString().contains("Kaviya R"));
        assertEquals(200, call(post("/api/moderator/profiles/" + id + "/verify"), anchor, null).status());
        assertEquals(403, call(put("/api/student/profile"), s, better.replace("ECE", "EEE")).status());                           // checked now: fixed again
    }

    @Test
    void anAnsweredQuestionDoesNotPopUpAgain() throws Exception {
        User s = student("Devi", ProfileStatus.VERIFIED); Event e = event("Lake", EventStatus.APPLICATIONS_CLOSED, 100, 5); yes(e, s);
        allocation.run(office, e.getId());
        notes.save(new Notification(s.getId(), "CONFIRM_REMINDER", e.getId(), "Confirm your seat")); notes.save(new Notification(s.getId(), "EVENT_ANNOUNCEMENT", e.getId(), "Bring water"));
        assertEquals(200, call(post("/api/student/events/" + e.getId() + "/confirm"), s, null).status());
        var open = notes.findByUserIdAndEventIdAndReadAtIsNull(s.getId(), e.getId());
        assertEquals(List.of("EVENT_ANNOUNCEMENT"), open.stream().map(Notification::getType).toList());                          // a message of the in-charge stays
    }

    @Test
    void attendanceCountsAsTheWorkItWas() throws Exception {
        User s = student("Elango", ProfileStatus.VERIFIED); Event e = event("Palm seed plantation", EventStatus.APPLICATIONS_CLOSED, -1, 5); e.setStartAt(Instant.now().minus(1, ChronoUnit.HOURS)); e.setEndAt(Instant.now().plus(1, ChronoUnit.HOURS)); events.save(e);
        EventApplication a = yes(e, s); a.setStatus(ApplicationStatus.SELECTED); apps.save(a); e.setStatus(EventStatus.ONGOING); events.save(e);
        attendance.manual(lead, e.getId(), s.getId(), null, AttendanceStatus.PRESENT, null, null); attendance.complete(lead, e.getId());
        Contribution c = contributions.findByStudent(s).get(0);
        assertEquals(ContributionCategory.PALM_SEED, c.getCategory()); assertNull(c.getCount());
        assertEquals(200, call(post("/api/student/events/" + e.getId() + "/report"), s, "{\"text\":\"Planted along the bund\",\"count\":40}").status());
        assertEquals(40, contributions.findByStudent(s).get(0).getCount());
        assertEquals(ContributionCategory.TELE_VERIFICATION, EventKinds.of("Scholarship tele-verification drive", false));
        assertEquals(ContributionCategory.PALM_SEED, EventKinds.of("Coimbatore tree plantation", false));
        assertEquals(ContributionCategory.PHYSICAL_VERIFICATION, EventKinds.of("Verification of the Kumar family", true));
        assertEquals(ContributionCategory.SCHOOL_VISIT, EventKinds.of("Government school science day", false));
        assertEquals(ContributionCategory.OTHER, EventKinds.of("Annual volunteers meet", false));
    }

    @Test
    void deletedAccountsAreNotStudentsAnyMore() throws Exception {
        student("Farida", ProfileStatus.VERIFIED); User gone = student("Gokul", ProfileStatus.VERIFIED);
        assertEquals(2, call(get("/api/office/home"), lead, null).body().get("students").asInt());
        int all = call(get("/api/office/reports/students-summary"), office, null).body().get("total").asInt();
        accounts.delete(gone);
        assertEquals(1, call(get("/api/office/home"), lead, null).body().get("students").asInt());
        assertEquals(1, call(get("/api/office/students"), lead, null).body().size());
        JsonNode sum = call(get("/api/office/reports/students-summary"), office, null).body();
        assertEquals(all - 1, sum.get("total").asInt());
        assertEquals(sum.get("total").asInt(), sum.get("signedUp").asInt() + sum.get("listed").asInt() + sum.get("samples").asInt());
    }

    @Test
    void aMistypedCityIsCorrected() {
        assertEquals("Chennai", PlaceNames.tidy("cheennai")); assertEquals("Marina Beach, Chennai", PlaceNames.tidy(" Marina  Beach, chennai "));
        assertEquals("Selvam Nagar, Salem", PlaceNames.tidy("Selvam Nagar, selam")); assertEquals("Maatram house", PlaceNames.tidy("Maatram house"));
    }
}
