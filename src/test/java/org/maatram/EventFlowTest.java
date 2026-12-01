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

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class EventFlowTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired org.maatram.service.AllocationService svc;
    @Autowired JwtService jwt;


    private User user(Role role, ProfileStatus ps) {
        User u = new User(UUID.randomUUID() + "@t.local");
        u.setRole(role);
        u = users.save(u);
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
    private String body(Instant deadline) {
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        return "{\"title\":\"Cleanup\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"Beach\",\"startAt\":\"" + start + "\",\"endAt\":\"" + start.plus(3, ChronoUnit.HOURS)
                + "\",\"applyDeadline\":\"" + deadline + "\",\"capacity\":5,\"buffer\":2,\"whatsappLink\":\"https://chat.whatsapp.com/secret\"}";
    }

    @Test
    void fullP2Flow() throws Exception {
        User mod = user(Role.MODERATOR, null);
        User ok = user(Role.STUDENT, ProfileStatus.VERIFIED);
        User pending = user(Role.STUDENT, ProfileStatus.PENDING);
        Instant deadline = Instant.now().plus(2, ChronoUnit.DAYS);

        // unauthenticated and wrong role are rejected
        mvc.perform(get("/api/office/events")).andExpect(status().is4xxClientError());
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body(deadline)), ok))
                .andExpect(status().isForbidden());

        // create DRAFT
        String res = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body(deadline)), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT")).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));

        // drafts are invisible to students
        mvc.perform(as(get("/api/student/events"), ok)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + id + ")]").isEmpty());

        // publish
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isConflict());

        // student view: visible, no whatsapp link leaked
        mvc.perform(as(get("/api/student/events"), ok)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + id + ")]").isNotEmpty())
                .andExpect(content().string(not(containsString("whatsapp"))));

        // unverified student blocked
        mvc.perform(as(get("/api/student/events"), pending)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\"}"), pending)).andExpect(status().isForbidden());

        // accept, then change to decline, then accept again
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\"}"), ok)).andExpect(status().isOk()).andExpect(jsonPath("$.myStatus").value("APPLIED"));
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"DECLINED\"}"), ok)).andExpect(status().isOk()).andExpect(jsonPath("$.myStatus").value("WITHDRAWN"));
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\"}"), ok)).andExpect(status().isOk()).andExpect(jsonPath("$.editsLeft").value(0));

        // sending the same answer again is not a change
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\",\"eagerness\":\"MEDIUM\"}"), ok)).andExpect(status().isOk());
        // both changes used: a third change is refused, but declining is always allowed, and then it is final
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\",\"eagerness\":\"HIGH\"}"), ok)).andExpect(status().isConflict());
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"DECLINED\"}"), ok)).andExpect(status().isOk()).andExpect(jsonPath("$.myResponse").value("DECLINED"));
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\"}"), ok)).andExpect(status().isConflict());

        // moderator sees exactly one application
        mvc.perform(as(get("/api/office/events/" + id + "/applications"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));

        // close; further responses rejected
        mvc.perform(as(post("/api/office/events/" + id + "/close-applications"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLICATIONS_CLOSED"));
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"DECLINED\"}"), ok)).andExpect(status().isConflict());
    }

    @Test
    void schedulerClosesExpiredEvents() throws Exception {
        Event e = new Event();
        e.setTitle("Old"); e.setVenue("V"); e.setStartAt(Instant.now().plus(5, ChronoUnit.DAYS));
        e.setEndAt(Instant.now().plus(6, ChronoUnit.DAYS)); e.setApplyDeadline(Instant.now().minusSeconds(5));
        e.setCapacity(1); e.setStatus(EventStatus.PUBLISHED);
        e = events.save(e);
        svc.closeExpiredAndAllocate();
        org.junit.jupiter.api.Assertions.assertEquals(EventStatus.ALLOCATED, events.findById(e.getId()).orElseThrow().getStatus());
    }

    @Test
    void invalidDatesRejected() throws Exception {
        User mod = user(Role.MODERATOR, null);
        Instant start = Instant.now().plus(1, ChronoUnit.DAYS);
        String bad = "{\"title\":\"x\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"v\",\"startAt\":\"" + start + "\",\"endAt\":\"" + start.minusSeconds(60)
                + "\",\"applyDeadline\":\"" + start.minusSeconds(3600) + "\",\"capacity\":1}";
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(bad), mod)).andExpect(status().isBadRequest());
    }

    @Test
    void homeVisitHidesTheAddressUntilAssigned() throws Exception {
        User mod = user(Role.MODERATOR, null);
        User st = user(Role.STUDENT, ProfileStatus.VERIFIED);
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        String body = "{\"title\":\"Physical verification\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"12 Gandhi Street, Avadi\",\"locationLink\":\"https://maps.google.com/?q=13.1,80.1\",\"startAt\":\"" + start
                + "\",\"capacity\":5,\"privateVisit\":true}";
        String res = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.capacity").value(1)).andExpect(jsonPath("$.privateVisit").value(true))
                .andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());
        // before a seat: no address, no map link, no distance
        mvc.perform(as(get("/api/student/events"), st)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + id + ")].venue").value("Address shared after you are assigned"))
                .andExpect(jsonPath("$[?(@.id==" + id + ")].locationLink").value(org.hamcrest.Matchers.contains((Object) null)))
                .andExpect(jsonPath("$[?(@.id==" + id + ")].privateVisit").value(true))
                .andExpect(content().string(not(containsString("Gandhi Street"))));
    }
}
