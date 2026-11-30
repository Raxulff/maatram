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
        String all = String.join(",",
                "{\"category\":\"PHYSICAL_VERIFICATION\",\"year\":2024,\"place\":\"Tambaram\",\"count\":5,\"proofUrl\":\"https://drive.google.com/x\"}",
                "{\"category\":\"PHYSICAL_VERIFICATION\",\"year\":2025,\"place\":\"Avadi\",\"count\":3}",
                "{\"category\":\"TELE_VERIFICATION\",\"year\":2025,\"count\":40,\"period\":\"June to August\",\"proofUrl\":\"https://x.y\"}",
                "{\"category\":\"PALM_SEED\",\"year\":2024,\"place\":\"Adyar\",\"count\":120}",
                "{\"category\":\"SCHOOL_VISIT\",\"year\":2025,\"place\":\"Govt High School, Avadi\",\"proofUrl\":\"https://drive.google.com/s\"}",
                "{\"category\":\"OTHER\",\"title\":\"Blood camp\",\"description\":\"Helped register donors\"}");
        batch(s, all).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$[0].title").value("Physical verification at Tambaram")).andExpect(jsonPath("$[0].year").value(2024))
                .andExpect(jsonPath("$[2].proofUrl").doesNotExist())                      // tele-verification never keeps a proof
                .andExpect(jsonPath("$[3].title").value("Palm seed plantation at Adyar (120 seeds)"))
                .andExpect(jsonPath("$[4].title").value("School visit: Govt High School, Avadi"))
                .andExpect(jsonPath("$[5].kind").value("PREVIOUS")).andExpect(jsonPath("$[0].hours").doesNotExist());
        // one bad card refuses the whole submission, and nothing is half-saved
        batch(s, "{\"category\":\"SCHOOL_VISIT\",\"year\":2024,\"place\":\"A\"},{\"category\":\"PHYSICAL_VERIFICATION\",\"year\":2024,\"place\":\"B\"}")
                .andExpect(status().isBadRequest()).andExpect(status().reason(org.hamcrest.Matchers.containsString("card 2")));
        batch(s, "{\"category\":\"TELE_VERIFICATION\",\"year\":2019,\"count\":4}").andExpect(status().isBadRequest());
        batch(s, "{\"category\":\"PALM_SEED\",\"year\":2024,\"place\":\"X\",\"proofUrl\":\"javascript:alert(1)\"}").andExpect(status().isBadRequest());
        batch(s, "{\"category\":\"SPOC\",\"year\":2024}").andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/student/contributions"), s)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(6));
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

    private Event event(String title, LocalDate day) {
        Event e = new Event();
        e.setTitle(title); e.setVenue("V");
        Instant start = day.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        e.setStartAt(start); e.setEndAt(start.plus(Duration.ofHours(2))); e.setApplyDeadline(Instant.now().plus(Duration.ofDays(3)));
        e.setCapacity(5); e.setStatus(EventStatus.PUBLISHED);
        return events.save(e);
    }
}
