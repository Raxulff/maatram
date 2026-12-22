package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.AvailabilityService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.*;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AvailabilityTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired JwtService jwt;

    private User user(Role role, ProfileStatus ps) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(role); u = users.save(u);
        if (ps != null) {
            StudentProfile p = new StudentProfile();
            p.setUser(u); p.setName("N"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setYear(2); p.setStatus(ps);
            profiles.save(p);
        }
        return u;
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private String datesBody(LocalDate... ds) {
        return "{\"dates\":[" + String.join(",", java.util.Arrays.stream(ds).map(d -> "\"" + d + "\"").toList()) + "]}";
    }

    @Test
    void eventDaysFollowIndiaTime() {
        Instant lateNight = LocalDate.of(2026, 12, 19).atTime(23, 0).atZone(AvailabilityService.IST).toInstant();
        assertEquals(java.util.Set.of(LocalDate.of(2026, 12, 19)), AvailabilityService.days(lateNight, lateNight.plus(Duration.ofMinutes(59))));
        assertEquals(java.util.Set.of(LocalDate.of(2026, 12, 19), LocalDate.of(2026, 12, 20)), AvailabilityService.days(lateNight, lateNight.plus(Duration.ofHours(3))));
    }

    @Test
    void studentsTickFreeDaysAndEventsShowWhetherTheyFit() throws Exception {
        User student = user(Role.STUDENT, ProfileStatus.VERIFIED);
        User mod = user(Role.MODERATOR, null);
        LocalDate today = LocalDate.now(AvailabilityService.IST);
        LocalDate free1 = today.plusDays(10), free2 = today.plusDays(11), notTicked = today.plusDays(12);

        mvc.perform(as(get("/api/student/availability"), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.set").value(false)).andExpect(jsonPath("$.days").value(30)).andExpect(jsonPath("$.from").value(today.toString()));
        // only today .. 29 days ahead can be ticked
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content(datesBody(today.minusDays(1))), student)).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content(datesBody(today.plusDays(30))), student)).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content(datesBody(free2, free1, free1)), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.set").value(true)).andExpect(jsonPath("$.dates.length()").value(2)).andExpect(jsonPath("$.dates[0]").value(free1.toString()));
        // students cannot use the office planner
        mvc.perform(as(get("/api/office/availability/heatmap"), student)).andExpect(status().isForbidden());

        Event one = event("Ticked day", free1), two = event("Not ticked", notTicked);
        String list = mvc.perform(as(get("/api/student/events"), student)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(list.matches("(?s).*\"title\":\"Ticked day\".*?\"availability\":\"FREE\".*"), list);
        assertTrue(list.matches("(?s).*\"title\":\"Not ticked\".*?\"availability\":\"NOT_FREE\".*"), list);

        Instant start = free1.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        mvc.perform(as(get("/api/office/availability/check").param("start", start.toString()).param("end", start.plus(Duration.ofHours(3)).toString()), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.free").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        mvc.perform(as(get("/api/office/availability/heatmap"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.days.length()").value(30)).andExpect(jsonPath("$.days[10].date").value(free1.toString()))
                .andExpect(jsonPath("$.days[10].free").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        // clearing every tick means "not shared" again
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"dates\":[]}"), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.set").value(false));
        events.deleteAll(java.util.List.of(one, two));
    }

    private org.springframework.test.web.servlet.ResultActions batch(User s, String entries) throws Exception {
        return mvc.perform(as(post("/api/student/contributions/batch").contentType(MediaType.APPLICATION_JSON).content("{\"entries\":[" + entries + "]}"), s));
    }

    @Test
    void theContributionWizardSavesEveryStepTogether() throws Exception {
        User s = user(Role.STUDENT, ProfileStatus.PENDING);
        var p = profiles.findByUser(s).orElseThrow(); p.setBatchStart(2024); p.setBatchEnd(2028); profiles.save(p);
        int thisYear = LocalDate.now(AvailabilityService.IST).getYear();
        mvc.perform(as(get("/api/student/contributions/years"), s)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value(2024)).andExpect(jsonPath("$.length()").value(thisYear - 2024 + 1));
        // a fresh student checks the refusals first: one bad card refuses the whole submission, nothing is half-saved
        User fresh = user(Role.STUDENT, ProfileStatus.PENDING);
        var fp = profiles.findByUser(fresh).orElseThrow(); fp.setBatchStart(2024); fp.setBatchEnd(2028); profiles.save(fp);
        batch(fresh, "{\"category\":\"SCHOOL_VISIT\",\"year\":2024,\"place\":\"A\"},{\"category\":\"PHYSICAL_VERIFICATION\",\"year\":2024}")
                .andExpect(status().isBadRequest()).andExpect(status().reason(org.hamcrest.Matchers.containsString("card 2")));
        batch(fresh, "{\"category\":\"TELE_VERIFICATION\",\"year\":2019,\"count\":4}").andExpect(status().isBadRequest());
        batch(fresh, "{\"category\":\"PALM_SEED\",\"year\":2024,\"place\":\"X\",\"proofUrl\":\"javascript:alert(1)\"}").andExpect(status().isBadRequest());
        batch(fresh, "{\"category\":\"SPOC\",\"year\":2024}").andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/student/contributions"), fresh)).andExpect(jsonPath("$.length()").value(0));

        String all = String.join(",",
                "{\"category\":\"PHYSICAL_VERIFICATION\",\"year\":2024,\"count\":5,\"proofUrl\":\"https://drive.google.com/x\"}",
                "{\"category\":\"PHYSICAL_VERIFICATION\",\"year\":2025,\"count\":3}",
                "{\"category\":\"TELE_VERIFICATION\",\"year\":2025,\"count\":40,\"period\":\"June to August\",\"proofUrl\":\"https://x.y\"}",
                "{\"category\":\"PALM_SEED\",\"year\":2024,\"place\":\"Adyar\",\"count\":120}",
                "{\"category\":\"SCHOOL_VISIT\",\"year\":2025,\"place\":\"Govt High School, Avadi\",\"proofUrl\":\"https://drive.google.com/s\"}",
                "{\"category\":\"OTHER\",\"title\":\"Blood camp\",\"description\":\"Helped register donors\"}");
        batch(s, all).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[0].title").value("Physical verification: 5 verifications in 2024")).andExpect(jsonPath("$[0].year").value(2024))
                .andExpect(jsonPath("$[0].place").doesNotExist())
                .andExpect(jsonPath("$[2].proofUrl").doesNotExist())                      // tele-verification never keeps a proof
                .andExpect(jsonPath("$[3].title").value("Palm seed plantation at Adyar (120 seeds)"))
                .andExpect(jsonPath("$[4].title").value("School visit: Govt High School, Avadi"))
                .andExpect(jsonPath("$[5].kind").value("PREVIOUS")).andExpect(jsonPath("$[0].hours").doesNotExist());
        mvc.perform(as(get("/api/student/contributions"), s)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6));
        // sent once: no second submission, and nothing can be removed
        batch(s, "{\"category\":\"OTHER\",\"title\":\"More\"}").andExpect(status().isConflict());
        String list = mvc.perform(as(get("/api/student/contributions"), s)).andReturn().getResponse().getContentAsString();
        long schoolId = Long.parseLong(list.replaceAll("(?s).*\"id\":(\\d+),\"student\".*?\"title\":\"School visit: Govt High School, Avadi\".*", "$1"));
        mvc.perform(as(delete("/api/student/contributions/" + schoolId), s)).andExpect(status().isForbidden());
        // the anchor (here the office) returns one; the student fixes it and sends it again
        User mod = user(Role.MODERATOR, null);
        mvc.perform(as(put("/api/student/contributions/" + schoolId + "/resubmit").contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SCHOOL_VISIT\",\"year\":2025,\"place\":\"GHS Avadi\"}"), s)).andExpect(status().isConflict());
        mvc.perform(as(post("/api/office/contributions/" + schoolId + "/reject").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Please give the full school name\"}"), mod)).andExpect(status().isOk());
        mvc.perform(as(put("/api/student/contributions/" + schoolId + "/resubmit").contentType(MediaType.APPLICATION_JSON).content("{\"category\":\"SCHOOL_VISIT\",\"year\":2025,\"place\":\"Government Higher Secondary School, Avadi\",\"proofUrl\":\"https://drive.google.com/s\"}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andExpect(jsonPath("$.rejectReason").doesNotExist())
                .andExpect(jsonPath("$.title").value("School visit: Government Higher Secondary School, Avadi"));
    }

    @Test
    void eventsBeyondTheTravelRangeCannotBeAccepted() throws Exception {
        User s = user(Role.STUDENT, ProfileStatus.VERIFIED);
        User mod = user(Role.MODERATOR, null);
        // venue positions come from Google Maps links too
        assertArrayEquals(new double[]{13.0128, 80.26}, AvailabilityService.coordsFromLink("https://www.google.com/maps/place/Adyar/@13.0128,80.26,15z"), 1e-9);
        assertArrayEquals(new double[]{11.02, 76.95}, AvailabilityService.coordsFromLink("https://maps.google.com/?q=11.02%2C76.95"), 1e-9);
        assertNull(AvailabilityService.coordsFromLink("https://maps.app.goo.gl/abc"));
        // home in Velachery, can travel 10 km
        mvc.perform(as(put("/api/student/travel").contentType(MediaType.APPLICATION_JSON).content("{\"area\":\"Velachery\",\"lat\":12.9815,\"lng\":80.218,\"km\":10}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.homeArea").value("Velachery")).andExpect(jsonPath("$.travelKm").value(10));
        mvc.perform(as(put("/api/student/travel").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":51.5,\"lng\":-0.12,\"km\":10}"), s)).andExpect(status().isBadRequest());
        LocalDate day = LocalDate.now(AvailabilityService.IST).plusDays(9);
        Event near = event("Adyar drive", day), far = event("Coimbatore drive", day);
        near.setVenueLat(13.0128); near.setVenueLng(80.26); events.save(near);
        far.setVenueLat(11.02); far.setVenueLng(76.95); events.save(far);
        String list = mvc.perform(as(get("/api/student/events"), s)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(list.matches("(?s).*\"title\":\"Adyar drive\".*?\"distanceKm\":5\\.\\d,\"travelKm\":10.*"), list);
        mvc.perform(as(post("/api/student/events/" + far.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\"}"), s))
                .andExpect(status().isConflict()).andExpect(status().reason(org.hamcrest.Matchers.containsString("travel range of 10 km")));
        mvc.perform(as(post("/api/student/events/" + far.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"DECLINED\"}"), s)).andExpect(status().isOk());
        mvc.perform(as(post("/api/student/events/" + near.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\"}"), s)).andExpect(status().isOk());
        // the planner counts this free student as too far for a Coimbatore venue
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content(datesBody(day)), s)).andExpect(status().isOk());
        Instant start = day.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        mvc.perform(as(get("/api/office/availability/check").param("start", start.toString()).param("lat", "11.02").param("lng", "76.95"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.tooFar").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        for (Event e : java.util.List.of(near, far)) { e = events.findById(e.getId()).orElseThrow(); e.setStatus(EventStatus.DRAFT); events.save(e); }   // hide from other tests
    }

    @Test
    void anchorVerifiesTheProfileAndItsPreviousWorkTogether() throws Exception {
        User s = user(Role.STUDENT, ProfileStatus.PENDING);
        var p = profiles.findByUser(s).orElseThrow(); p.setCollege("Anchor Test College"); profiles.save(p);
        User anchor = new User(UUID.randomUUID() + "@t.local"); anchor.setRole(Role.ANCHOR); anchor.setCollege("anchor test college"); anchor = users.save(anchor);
        batch(s, "{\"category\":\"SCHOOL_VISIT\",\"year\":" + LocalDate.now(AvailabilityService.IST).getYear() + ",\"place\":\"GHS\"}").andExpect(status().isOk());
        mvc.perform(as(post("/api/moderator/profiles/" + p.getId() + "/verify").param("acceptContributions", "true"), anchor)).andExpect(status().isOk());
        mvc.perform(as(get("/api/student/contributions"), s)).andExpect(jsonPath("$[0].status").value("VERIFIED"));
        // now verified: outside volunteering can be claimed, and is checked by the zone in-charge
        mvc.perform(as(post("/api/student/contributions/outside").contentType(MediaType.APPLICATION_JSON)
                .content("{\"organisation\":\"NSS\",\"title\":\"Village camp\",\"date\":\"" + LocalDate.now().minusDays(3) + "\",\"proofUrl\":\"https://drive.google.com/x\"}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.kind").value("OUTSIDE")).andExpect(jsonPath("$.place").value("NSS")).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(as(post("/api/student/contributions/outside").contentType(MediaType.APPLICATION_JSON)
                .content("{\"organisation\":\"NSS\",\"title\":\"Future\",\"date\":\"" + LocalDate.now().plusDays(3) + "\"}"), s)).andExpect(status().isBadRequest());
    }

    @Test
    void distanceIsFromTheNearestOfHomeCollegeOrWhereYouAreNow() throws Exception {
        User s = user(Role.STUDENT, ProfileStatus.VERIFIED);
        var p = profiles.findByUser(s).orElseThrow(); p.setCollege("Kumaraguru College of Technology"); profiles.save(p);   // a Coimbatore college
        LocalDate day = LocalDate.now(AvailabilityService.IST).plusDays(9);
        Event chennai = event("Chennai drive", day); chennai.setVenueLat(13.0128); chennai.setVenueLng(80.26); events.save(chennai);
        Event cbe = event("Coimbatore drive", day); cbe.setVenueLat(11.02); cbe.setVenueLng(76.95); events.save(cbe);
        // home in Velachery, 15 km range: Chennai is near home, Coimbatore is near college
        mvc.perform(as(put("/api/student/travel").contentType(MediaType.APPLICATION_JSON).content("{\"area\":\"Velachery\",\"lat\":12.9815,\"lng\":80.218,\"km\":15}"), s)).andExpect(status().isOk());
        String list = mvc.perform(as(get("/api/student/events"), s)).andReturn().getResponse().getContentAsString();
        assertTrue(list.matches("(?s).*\"title\":\"Chennai drive\".*?\"distanceFrom\":\"home\".*"), list);
        assertTrue(list.matches("(?s).*\"title\":\"Coimbatore drive\".*?\"distanceFrom\":\"college\".*"), list);
        // travelling: share where you are now (Madurai) and an event there becomes reachable
        Event madurai = event("Madurai drive", day); madurai.setVenueLat(9.93); madurai.setVenueLng(78.12); events.save(madurai);
        mvc.perform(as(post("/api/student/events/" + madurai.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\"}"), s)).andExpect(status().isConflict());
        mvc.perform(as(put("/api/student/travel").contentType(MediaType.APPLICATION_JSON).content("{\"lat\":9.925,\"lng\":78.119,\"spot\":\"now\"}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nowLat").value(9.925)).andExpect(jsonPath("$.homeArea").value("Velachery"));
        mvc.perform(as(post("/api/student/events/" + madurai.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\"}"), s)).andExpect(status().isOk());
        for (Event e : java.util.List.of(chennai, cbe, madurai)) { e = events.findById(e.getId()).orElseThrow(); e.setStatus(EventStatus.DRAFT); events.save(e); }
    }

    @Autowired ContributionRepository contributionRepo;

    @Test
    void autoJoinNoLimitAndFairBoard() throws Exception {
        LocalDate day = LocalDate.now(AvailabilityService.IST).plusDays(8);
        User busyBee = user(Role.STUDENT, ProfileStatus.VERIFIED), newbie = user(Role.STUDENT, ProfileStatus.VERIFIED);
        // busyBee already did a lot (2 x 10 + 15 = 35 points); newbie did nothing
        for (ContributionCategory cat : new ContributionCategory[]{ContributionCategory.PHYSICAL_VERIFICATION, ContributionCategory.SCHOOL_VISIT, ContributionCategory.OTHER}) {
            Contribution c = new Contribution(); c.setStudent(busyBee); c.setTitle("x"); c.setDate(LocalDate.now()); c.setCategory(cat); c.setStatus(ContributionStatus.VERIFIED); contributionRepo.save(c);
        }
        // no-limit travel range and automatic joining
        for (User u : java.util.List.of(busyBee, newbie)) {
            mvc.perform(as(put("/api/student/travel").contentType(MediaType.APPLICATION_JSON).content("{\"km\":0}"), u)).andExpect(status().isOk()).andExpect(jsonPath("$.travelKm").value(0));
            mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content(datesBody(day)), u)).andExpect(status().isOk());
        }
        mvc.perform(as(put("/api/student/auto").contentType(MediaType.APPLICATION_JSON).content("{\"on\":true,\"eagerness\":\"HIGH\"}"), busyBee)).andExpect(status().isOk()).andExpect(jsonPath("$.autoJoin").value(true));
        mvc.perform(as(put("/api/student/auto").contentType(MediaType.APPLICATION_JSON).content("{\"on\":true,\"eagerness\":\"LOW\"}"), newbie)).andExpect(status().isOk());
        // a far-away event, one seat and no buffer: both are joined automatically when it is published
        User mod = user(Role.MODERATOR, null);
        Instant start = day.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        String body = "{\"title\":\"Auto drive\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"Far away\",\"startAt\":\"" + start + "\",\"endAt\":\"" + start.plus(Duration.ofHours(3))
                + "\",\"applyDeadline\":\"" + Instant.now().plus(Duration.ofDays(2)) + "\",\"capacity\":1,\"buffer\":0,\"venueLat\":8.18,\"venueLng\":77.41}";
        String res = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body), mod)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());
        String mine = mvc.perform(as(get("/api/student/events"), newbie)).andReturn().getResponse().getContentAsString();
        assertTrue(mine.matches("(?s).*\"title\":\"Auto drive\".*?\"myResponse\":\"ACCEPTED\".*?\"autoJoined\":true.*"), mine);
        // the board: both start level, so the one who volunteered more goes first; one seat, one out; a student sees only their own points and credits
        mvc.perform(as(get("/api/student/events/" + id + "/board"), newbie)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].me").value(false)).andExpect(jsonPath("$[0].outcome").value("SEAT")).andExpect(jsonPath("$[1].outcome").value("OUT"))
                .andExpect(jsonPath("$[?(@.me == true)].points").value(org.hamcrest.Matchers.contains(0)))
                .andExpect(jsonPath("$[?(@.me == true)].credits").value(org.hamcrest.Matchers.contains(0.0)))
                .andExpect(jsonPath("$[?(@.me == false)].points").isEmpty()).andExpect(jsonPath("$[?(@.me == false)].credits").isEmpty())
                .andExpect(jsonPath("$[0].email").doesNotExist()).andExpect(jsonPath("$[1].email").doesNotExist());
        Event e = events.findById(id).orElseThrow(); e.setStatus(EventStatus.DRAFT); events.save(e);
    }

    private Event event(String title, LocalDate day) {
        Event e = new Event();
        e.setTitle(title); e.setVenue("V");
        Instant start = day.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        e.setStartAt(start); e.setEndAt(start.plus(Duration.ofHours(2))); e.setApplyDeadline(Instant.now().plus(Duration.ofDays(3)));
        e.setCapacity(5); e.setStatus(EventStatus.PUBLISHED);
        return events.save(e);
    }
}
