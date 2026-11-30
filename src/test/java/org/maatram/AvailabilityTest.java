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
import java.time.temporal.TemporalAdjusters;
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
    /** Saturday free all day, every other slot busy. */
    private static String saturdaysOnly() { StringBuilder s = new StringBuilder("0".repeat(21)); for (int i = 15; i < 18; i++) s.setCharAt(i, '1'); return s.toString(); }

    @Test
    void timeSlotsFollowIndiaTime() {
        LocalDate sat = LocalDate.of(2026, 12, 19);                       // a Saturday
        Instant nineIst = sat.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        var w = AvailabilityService.window(nineIst, nineIst.plus(Duration.ofHours(2)));
        assertEquals(java.util.Set.of(15), w.slots(), "Saturday morning is slot 15");
        var w2 = AvailabilityService.window(nineIst, nineIst.plus(Duration.ofHours(5)));   // 9 am - 2 pm: morning + afternoon
        assertEquals(java.util.Set.of(15, 16), w2.slots());
    }

    @Test
    void studentsSetTheirTimesAndEventsShowWhetherTheyFit() throws Exception {
        User student = user(Role.STUDENT, ProfileStatus.VERIFIED);
        User mod = user(Role.MODERATOR, null);
        LocalDate today = LocalDate.now(AvailabilityService.IST);
        LocalDate examSat = today.plusDays(12).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        LocalDate freeSat = examSat.plusWeeks(1);

        mvc.perform(as(get("/api/student/availability"), student)).andExpect(status().isOk()).andExpect(jsonPath("$.set").value(false));
        // bad input is refused
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"weekly\":\"101\",\"busy\":[]}"), student))
                .andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"weekly\":\"" + saturdaysOnly() + "\",\"busy\":[{\"from\":\""
                + examSat + "\",\"to\":\"" + examSat.minusDays(2) + "\",\"reason\":\"x\"}]}"), student)).andExpect(status().isBadRequest());
        // save: Saturdays free, exams around examSat, and an old period that is dropped
        String body = "{\"weekly\":\"" + saturdaysOnly() + "\",\"busy\":[{\"from\":\"" + examSat.minusDays(3) + "\",\"to\":\"" + examSat.plusDays(3)
                + "\",\"reason\":\"Semester exams\"},{\"from\":\"" + today.minusDays(20) + "\",\"to\":\"" + today.minusDays(10) + "\",\"reason\":\"Old\"}]}";
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content(body), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.set").value(true)).andExpect(jsonPath("$.busy.length()").value(1)).andExpect(jsonPath("$.busy[0].reason").value("Semester exams"));
        // students cannot use the office planner
        mvc.perform(as(get("/api/office/availability/heatmap"), student)).andExpect(status().isForbidden());

        Event exam = event("During exams", examSat), free = event("Free Saturday", freeSat), weekday = event("Weekday", freeSat.minusDays(3));
        String list = mvc.perform(as(get("/api/student/events"), student)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertTrue(list.matches("(?s).*\"title\":\"During exams\".*?\"availability\":\"BUSY\",\"busyReason\":\"Semester exams\".*"), list);
        assertTrue(list.matches("(?s).*\"title\":\"Free Saturday\".*?\"availability\":\"FREE\".*"), list);
        assertTrue(list.matches("(?s).*\"title\":\"Weekday\".*?\"availability\":\"NOT_FREE\".*"), list);

        // the office sees this student among the free ones on the free Saturday, and as busy during exams
        Instant freeStart = freeSat.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        mvc.perform(as(get("/api/office/availability/check").param("start", freeStart.toString()).param("end", freeStart.plus(Duration.ofHours(2)).toString()), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.free").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        Instant examStart = examSat.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        mvc.perform(as(get("/api/office/availability/check").param("start", examStart.toString()), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.busyReasons['Semester exams']").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
        mvc.perform(as(get("/api/office/availability/heatmap").param("from", examSat.toString()).param("days", "8"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.days.length()").value(8))
                .andExpect(jsonPath("$.days[7].free[0]").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));   // the Saturday after exams
        events.deleteAll(java.util.List.of(exam, free, weekday));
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

    private Event event(String title, LocalDate day) {
        Event e = new Event();
        e.setTitle(title); e.setVenue("V");
        Instant start = day.atTime(9, 0).atZone(AvailabilityService.IST).toInstant();
        e.setStartAt(start); e.setEndAt(start.plus(Duration.ofHours(2))); e.setApplyDeadline(Instant.now().plus(Duration.ofDays(3)));
        e.setCapacity(5); e.setStatus(EventStatus.PUBLISHED);
        return events.save(e);
    }
}
