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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Messages to students, the volunteering details form, and replacing a deleted official. */
@SpringBootTest
@AutoConfigureMockMvc
class OfficeFeaturesTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired NotificationRepository notifications;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendanceRepo;
    @Autowired AuditLogRepository audit;
    @Autowired JwtService jwt;

    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private User student(String college) {
        User u = user(Role.STUDENT);
        StudentProfile p = new StudentProfile(); p.setUser(u); p.setName("S"); p.setCollege(college); p.setBranch("B"); p.setDegree("D"); p.setStatus(ProfileStatus.VERIFIED); profiles.save(p);
        return u;
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) { return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail())); }
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) { return b.contentType(MediaType.APPLICATION_JSON).content(body); }
    private long office(User u) { return notifications.findByUserIdOrderByIdDesc(u.getId()).stream().filter(n -> n.getType().equals("OFFICE_ANNOUNCEMENT")).count(); }

    @Test
    void anchorMessagesReachOnlyTheirStudents() throws Exception {
        String college = "Msg College " + UUID.randomUUID();
        User anchor = user(Role.ANCHOR); anchor.setCollege(college); users.save(anchor);
        User mine = student(college), other = student("Some Other College " + UUID.randomUUID());

        mvc.perform(as(json(post("/api/office/messages"), "{\"text\":\"  \"}"), anchor)).andExpect(status().isBadRequest());
        mvc.perform(as(json(post("/api/office/messages"), "{\"text\":\"Drive starts 8 AM at the lake gate\"}"), mine)).andExpect(status().isForbidden());
        mvc.perform(as(json(post("/api/office/messages"), "{\"text\":\"Drive starts 8 AM at the lake gate\"}"), anchor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sent").value(1));
        assertEquals(1, office(mine));
        assertEquals(0, office(other));
        assertTrue(notifications.findByUserIdOrderByIdDesc(mine.getId()).get(0).getMessage().contains("lake gate"));
        mvc.perform(as(get("/api/office/messages"), anchor)).andExpect(status().isOk()).andExpect(jsonPath("$[0].recipients").value(1));
    }

    @Test
    void seatedStudentsFillDetailsWhileTheVolunteeringIsOn() throws Exception {
        User mod = user(Role.MODERATOR);
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        String res = mvc.perform(as(json(post("/api/office/events"),
                "{\"title\":\"Palm seed drive\",\"venue\":\"Adyar\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"startAt\":\"" + start + "\",\"capacity\":1}"), mod))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());
        User a = student("C"), b = student("C");
        mvc.perform(as(json(post("/api/student/events/" + id + "/respond"), "{\"response\":\"ACCEPTED\",\"eagerness\":\"HIGH\"}"), a)).andExpect(status().isOk());
        mvc.perform(as(json(post("/api/student/events/" + id + "/respond"), "{\"response\":\"ACCEPTED\",\"eagerness\":\"HIGH\"}"), b)).andExpect(status().isOk());

        // before seats are given, nobody can fill it
        mvc.perform(as(json(post("/api/student/events/" + id + "/report"), "{\"text\":\"x\"}"), a)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/events/" + id + "/close-applications"), mod)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/events/" + id + "/run-allocation"), mod)).andExpect(status().isOk());

        // the form opens when the volunteering starts, not days before it
        for (User s : new User[]{a, b}) {
            mvc.perform(as(get("/api/student/events/" + id + "/report"), s)).andExpect(jsonPath("$.open").value(false));
            mvc.perform(as(json(post("/api/student/events/" + id + "/report"), "{\"text\":\"too early\"}"), s)).andExpect(status().is4xxClientError());
        }
        Event e = events.findById(id).orElseThrow(); e.setStatus(EventStatus.ONGOING); e.setStartAt(Instant.now().minus(1, ChronoUnit.HOURS)); e.setEndAt(Instant.now().plus(2, ChronoUnit.HOURS)); events.save(e);
        User seated = null, waiting = null;
        for (User s : new User[]{a, b}) {
            String r = mvc.perform(as(get("/api/student/events/" + id + "/report"), s)).andReturn().getResponse().getContentAsString();
            int code = mvc.perform(as(json(post("/api/student/events/" + id + "/report"), "{\"text\":\"Planted 40 seeds\",\"count\":40,\"link\":\"https://drive.google.com/x\"}"), s))
                    .andReturn().getResponse().getStatus();
            if (code == 200) seated = s; else { assertEquals(403, code); waiting = s; }
        }
        assertNotNull(seated); assertNotNull(waiting);
        // a non-https link is refused; the saved details come back
        mvc.perform(as(json(post("/api/student/events/" + id + "/report"), "{\"text\":\"x\",\"link\":\"http://x\"}"), seated)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/student/events/" + id + "/report"), seated)).andExpect(jsonPath("$.filled").value(true)).andExpect(jsonPath("$.count").value(40));

        // finished: the details can still be written for two days, then the form is closed
        e = events.findById(id).orElseThrow(); e.setStatus(EventStatus.COMPLETED); e.setStartAt(Instant.now().minus(30, ChronoUnit.HOURS)); e.setEndAt(Instant.now().minus(26, ChronoUnit.HOURS)); events.save(e);
        mvc.perform(as(json(post("/api/student/events/" + id + "/report"), "{\"text\":\"Planted 40 seeds\"}"), seated)).andExpect(status().isOk());
        mvc.perform(as(get("/api/student/events/" + id + "/report"), seated)).andExpect(jsonPath("$.open").value(true));
        e = events.findById(id).orElseThrow(); e.setEndAt(Instant.now().minus(49, ChronoUnit.HOURS)); events.save(e);
        mvc.perform(as(get("/api/student/events/" + id + "/report"), seated)).andExpect(jsonPath("$.open").value(false));
        mvc.perform(as(json(post("/api/student/events/" + id + "/report"), "{\"text\":\"late\"}"), seated)).andExpect(status().isConflict());
        mvc.perform(as(get("/api/student/events/" + id + "/report"), seated)).andExpect(jsonPath("$.text").value("Planted 40 seeds"));
    }

    @Test
    void zoneTypedAsZone2MatchesZone2() throws Exception {
        assertEquals("Zone 2", org.maatram.service.Names.zone("zone2"));
        assertEquals("Zone 2", org.maatram.service.Names.zone(" Zone - 02 "));
        User mod = user(Role.MODERATOR);
        String n = String.valueOf(500 + new java.util.Random().nextInt(400));
        String email = "zone" + n + "." + UUID.randomUUID() + "@t.local";
        mvc.perform(as(json(post("/api/office/staff"), "{\"email\":\"" + email + "\",\"password\":\"Strong#Pass1\",\"role\":\"ZONE_INCHARGE\",\"zone\":\"zone" + n + "\"}"), mod))
                .andExpect(status().isOk());
        User zi = users.findByEmail(email).orElseThrow();
        assertEquals("Zone " + n, zi.getZone());
        // the same zone typed differently is still taken
        mvc.perform(as(json(post("/api/office/staff"), "{\"email\":\"y." + UUID.randomUUID() + "@t.local\",\"password\":\"Strong#Pass1\",\"role\":\"ZONE_INCHARGE\",\"zone\":\"Zone-" + n + "\"}"), mod))
                .andExpect(status().isConflict());
        // an account saved the old way ("zone2") can still make events for "Zone 2"
        zi.setZone("zone" + n); users.save(zi);
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        mvc.perform(as(json(post("/api/office/events"),
                "{\"title\":\"Drive\",\"venue\":\"Adyar\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"zone\":\"Zone " + n + "\",\"startAt\":\"" + start + "\",\"capacity\":5}"), zi))
                .andExpect(status().isOk()).andExpect(jsonPath("$.zone").value("Zone " + n));
        mvc.perform(as(json(post("/api/office/events"),
                "{\"title\":\"Drive\",\"venue\":\"Adyar\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"zone\":\"Zone 1\",\"startAt\":\"" + start + "\",\"capacity\":5}"), zi))
                .andExpect(status().isBadRequest());
    }

    @Autowired ContributionRepository contributionRepo;

    @Test
    void zoneInChargeChoosesWhoGetsSeatsFirst() throws Exception {
        User mod = user(Role.MODERATOR);
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        String res = mvc.perform(as(json(post("/api/office/events"),
                "{\"title\":\"Palm seed drive\",\"venue\":\"Adyar\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"startAt\":\"" + start + "\",\"capacity\":1,\"buffer\":0}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.priority").value("EQUAL")).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());
        User fresh = student("C"), experienced = student("C");
        Contribution c = new Contribution(); c.setStudent(experienced); c.setTitle("x"); c.setDate(java.time.LocalDate.now()); c.setKind(ContributionKind.PREVIOUS);
        c.setCategory(ContributionCategory.SCHOOL_VISIT); c.setStatus(ContributionStatus.VERIFIED); contributionRepo.save(c);
        for (User s : new User[]{fresh, experienced})
            mvc.perform(as(json(post("/api/student/events/" + id + "/respond"), "{\"response\":\"ACCEPTED\",\"eagerness\":\"HIGH\"}"), s)).andExpect(status().isOk());

        // students cannot choose; a wrong value is refused
        mvc.perform(as(json(post("/api/office/events/" + id + "/priority"), "{\"mode\":\"MORE_POINTS\"}"), fresh)).andExpect(status().isForbidden());
        mvc.perform(as(json(post("/api/office/events/" + id + "/priority"), "{\"mode\":\"RICH\"}"), mod)).andExpect(status().isBadRequest());
        // More points first: the experienced student gets the one seat
        mvc.perform(as(json(post("/api/office/events/" + id + "/priority"), "{\"mode\":\"MORE_POINTS\"}"), mod)).andExpect(status().isOk()).andExpect(jsonPath("$.priority").value("MORE_POINTS"));
        mvc.perform(as(get("/api/student/events/" + id + "/board"), fresh)).andExpect(jsonPath("$[0].me").value(false));
        mvc.perform(as(post("/api/office/events/" + id + "/close-applications"), mod)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/events/" + id + "/run-allocation"), mod)).andExpect(status().isOk());
        mvc.perform(as(get("/api/student/events/" + id + "/report"), experienced)).andExpect(status().isOk());
        assertEquals("SELECTED", mvc.perform(as(get("/api/student/events"), experienced)).andReturn().getResponse().getContentAsString()
                .replaceAll("(?s).*\\{\"id\":" + id + ",.*?\"myStatus\":\"([A-Z_]+)\".*", "$1"));
        // back to Equal chance and run again: both start level, so the one who volunteered more goes first
        mvc.perform(as(json(post("/api/office/events/" + id + "/priority"), "{\"mode\":\"EQUAL\"}"), mod)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/events/" + id + "/run-allocation"), mod)).andExpect(status().isOk());
        Event ev = events.findById(id).orElseThrow();
        assertEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(ev, experienced).orElseThrow().getStatus());
        assertEquals(1, apps.findByEvent(ev).stream().filter(a -> a.getStatus() == ApplicationStatus.SELECTED).count());
        mvc.perform(as(get("/api/office/events/" + id + "/board"), mod)).andExpect(jsonPath("$[*].count").value(org.hamcrest.Matchers.contains(0, 0)));
    }

    @Test
    void theStudentWhoHasNotBeenThereGetsTheNextSeat() throws Exception {
        User mod = user(Role.MODERATOR);
        User unlucky = student("C");
        User lucky = student("C");
        // three earlier volunteerings, one seat for the two of them each time: lucky always got it, and once did not come
        for (int i = 1; i <= 3; i++) {
            Event old = new Event(); old.setTitle("Old " + i); old.setVenue("V"); old.setCapacity(1); old.setBuffer(0); old.setCreatedBy(mod.getId());
            old.setStartAt(Instant.now().minus(40 - i, ChronoUnit.DAYS)); old.setEndAt(old.getStartAt().plus(3, ChronoUnit.HOURS)); old.setApplyDeadline(old.getStartAt().minus(2, ChronoUnit.DAYS)); old.setStatus(EventStatus.COMPLETED);
            old = events.save(old);
            EventApplication a = new EventApplication(); a.setEvent(old); a.setStudent(unlucky); a.setResponse(ApplicationResponse.ACCEPTED);
            a.setStatus(ApplicationStatus.NOT_SELECTED); a.setSource(ApplicationSource.ALGORITHM); a.setPriorityRank(2); a.setAppliedAt(old.getStartAt().minus(5, ChronoUnit.DAYS));
            apps.save(a);
            EventApplication b = new EventApplication(); b.setEvent(old); b.setStudent(lucky); b.setResponse(ApplicationResponse.ACCEPTED);
            b.setStatus(ApplicationStatus.SELECTED); b.setSource(ApplicationSource.ALGORITHM); b.setPriorityRank(1); b.setAppliedAt(a.getAppliedAt());
            apps.save(b);
            Attendance x = new Attendance(); x.setEvent(old); x.setStudent(lucky); x.setStatus(i == 3 ? AttendanceStatus.ABSENT : AttendanceStatus.PRESENT); x.setMethod(AttendanceMethod.QR); x.setMarkedAt(old.getEndAt()); attendanceRepo.save(x);
        }
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        String res = mvc.perform(as(json(post("/api/office/events"),
                "{\"title\":\"Tele drive\",\"venue\":\"Office\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"startAt\":\"" + start + "\",\"capacity\":1,\"buffer\":0}"), mod))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());
        java.util.List<User> others = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) others.add(student("C"));
        others.add(unlucky); others.add(lucky);
        for (User s : others) mvc.perform(as(json(post("/api/student/events/" + id + "/respond"), "{\"response\":\"ACCEPTED\"}"), s)).andExpect(status().isOk());
        // unlucky was never there, like the six new ones; the same count, so A to Z. Lucky was there twice, and missed the last one
        mvc.perform(as(get("/api/student/events/" + id + "/board"), unlucky))
                .andExpect(jsonPath("$[?(@.me == true)].count").value(org.hamcrest.Matchers.contains(0))).andExpect(jsonPath("$[7].me").value(false));
        mvc.perform(as(get("/api/student/events/" + id + "/board"), lucky))
                .andExpect(jsonPath("$[7].me").value(true)).andExpect(jsonPath("$[7].count").value(2)).andExpect(jsonPath("$[7].noShows").value(1)).andExpect(jsonPath("$[7].missed").value(1));
        mvc.perform(as(post("/api/office/events/" + id + "/close-applications"), mod)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/events/" + id + "/run-allocation"), mod)).andExpect(status().isOk());
        assertNotEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(events.findById(id).orElseThrow(), lucky).orElseThrow().getStatus());
    }

    @Test
    void pointsFollowTheTypeOfVolunteering() throws Exception {
        java.util.function.BiFunction<ContributionKind, ContributionCategory, Integer> pts = (kind, cat) -> {
            Contribution c = new Contribution(); c.setKind(kind); c.setCategory(cat); c.setStatus(ContributionStatus.VERIFIED);
            return org.maatram.service.VolunteerPoints.of(c);
        };
        assertEquals(10, pts.apply(ContributionKind.PREVIOUS, ContributionCategory.PHYSICAL_VERIFICATION));
        assertEquals(3, pts.apply(ContributionKind.PREVIOUS, ContributionCategory.TELE_VERIFICATION));
        assertEquals(10, pts.apply(ContributionKind.PREVIOUS, ContributionCategory.PALM_SEED));
        assertEquals(10, pts.apply(ContributionKind.PREVIOUS, ContributionCategory.SCHOOL_VISIT));
        assertEquals(15, pts.apply(ContributionKind.PREVIOUS, ContributionCategory.OTHER));
        assertEquals(3, pts.apply(ContributionKind.OUTSIDE, ContributionCategory.TELE_VERIFICATION));   // claimed: by its type
        assertEquals(15, pts.apply(ContributionKind.OUTSIDE, ContributionCategory.OTHER));
        // Maatram volunteering attended: 5 for coming, and the points of the work
        assertEquals(8, pts.apply(ContributionKind.CURRENT, ContributionCategory.TELE_VERIFICATION));
        assertEquals(15, pts.apply(ContributionKind.CURRENT, ContributionCategory.PALM_SEED));
        assertEquals(15, pts.apply(ContributionKind.CURRENT, ContributionCategory.SCHOOL_VISIT));
        assertEquals(15, pts.apply(ContributionKind.CURRENT, ContributionCategory.PHYSICAL_VERIFICATION));
        assertEquals(20, pts.apply(ContributionKind.CURRENT, ContributionCategory.OTHER));

        // a claim keeps the type the student chose
        User s = student("C");
        String res = mvc.perform(as(json(post("/api/student/contributions/outside"),
                "{\"title\":\"Called 20 families\",\"date\":\"" + java.time.LocalDate.now().minusDays(3) + "\",\"category\":\"TELE_VERIFICATION\"}"), s))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(res.contains("\"category\":\"TELE_VERIFICATION\""), res);
    }

    @Test
    void aDemoTourAccountNeverTakesARealZone() throws Exception {
        mvc.perform(post("/api/auth/demo").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ZONE_INCHARGE\"}")).andExpect(status().isOk());
        User demo = users.findAll().stream().filter(u -> org.maatram.service.DemoService.isDemo(u.getEmail()) && u.getRole() == Role.ZONE_INCHARGE).findFirst().orElseThrow();
        assertNotNull(demo.getZone());
        User mod = user(Role.MODERATOR);
        // a real in-charge for the demo's zone is created (unless a real one already has it from another test)
        boolean realTaken = users.findAll().stream().anyMatch(u -> u.getRole() == Role.ZONE_INCHARGE && u.getStaffStatus() == null
                && !org.maatram.service.DemoService.isDemo(u.getEmail()) && org.maatram.service.Names.key(u.getZone()).equals(org.maatram.service.Names.key(demo.getZone())));
        mvc.perform(as(json(post("/api/office/staff"), "{\"email\":\"real." + UUID.randomUUID() + "@t.local\",\"password\":\"Strong#Pass1\",\"role\":\"ZONE_INCHARGE\",\"zone\":\"" + demo.getZone() + "\"}"), mod))
                .andExpect(realTaken ? status().isConflict() : status().isOk());
        // the team list never shows demo accounts
        String list = mvc.perform(as(get("/api/office/staff"), mod)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(list.contains(org.maatram.service.DemoService.DOMAIN));
    }

    @Test
    void aDeletedZoneInChargeCanBeReplaced() throws Exception {
        User mod = user(Role.MODERATOR);
        String zone = "Zone R" + UUID.randomUUID().toString().substring(0, 6);
        String first = "first." + UUID.randomUUID() + "@t.local";
        String res = mvc.perform(as(json(post("/api/office/staff"), "{\"email\":\"" + first + "\",\"password\":\"Strong#Pass1\",\"role\":\"ZONE_INCHARGE\",\"zone\":\"" + zone + "\"}"), mod))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long oldId = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        // the zone is taken while the first one exists
        mvc.perform(as(json(post("/api/office/staff"), "{\"email\":\"x." + UUID.randomUUID() + "@t.local\",\"password\":\"Strong#Pass1\",\"role\":\"ZONE_INCHARGE\",\"zone\":\"" + zone + "\"}"), mod))
                .andExpect(status().isConflict());
        mvc.perform(as(json(post("/api/office/staff/" + oldId + "/delete"), "{\"confirm\":\"DELETE\"}"), mod)).andExpect(status().isOk());
        // the deleted account remembers its email so the seed never brings it back
        assertTrue(audit.existsByActionAndBeforeState("ACCOUNT_DELETED", first));

        // a new in-charge for the same zone, even reusing the same email
        mvc.perform(as(json(post("/api/office/staff"), "{\"email\":\"" + first + "\",\"password\":\"Strong#Pass2\",\"role\":\"ZONE_INCHARGE\",\"zone\":\"" + zone + "\"}"), mod))
                .andExpect(status().isOk());
        User fresh = users.findByEmail(first).orElseThrow();
        assertNotEquals(oldId, fresh.getId());
        assertNull(fresh.getStaffStatus());
        mvc.perform(as(get("/api/office/messages"), fresh)).andExpect(status().isOk());   // the new account works
    }
}
