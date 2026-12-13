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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class InstructionVisibilityTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired JwtService jwt;

    private User user(Role role, boolean profile, int verified) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(role); u = users.save(u);
        if (profile) {
            StudentProfile p = new StudentProfile(); p.setUser(u); p.setName("N"); p.setCollege("C"); p.setBranch("B");
            p.setDegree("D"); p.setYear(2); p.setStatus(ProfileStatus.VERIFIED); profiles.save(p);
        }
        for (int i = 0; i < verified; i++) {
            Contribution c = new Contribution(); c.setStudent(u); c.setTitle("t"); c.setDate(java.time.LocalDate.now());
            c.setStatus(ContributionStatus.VERIFIED); contributions.save(c);
        }
        return u;
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private void respond(Event e, User s) throws Exception {
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"ACCEPTED\"}"), s)).andExpect(status().isOk());
    }

    @Test
    void onlySelectedStudentsSeeLinkAndInstructions() throws Exception {
        User mod = user(Role.MODERATOR, false, 0);
        Event e = new Event();
        e.setTitle("E"); e.setVenue("V"); e.setCapacity(1); e.setBuffer(1); e.setWhatsappLink("https://chat.whatsapp.com/secret-group");
        e.setStartAt(Instant.now().plus(10, ChronoUnit.DAYS)); e.setEndAt(Instant.now().plus(11, ChronoUnit.DAYS));
        e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS)); e.setStatus(EventStatus.PUBLISHED); e.setCreatedBy(mod.getId());
        e = events.save(e);
        User s1 = user(Role.STUDENT, true, 0), s2 = user(Role.STUDENT, true, 2), s3 = user(Role.STUDENT, true, 5),
             stranger = user(Role.STUDENT, true, 0);
        respond(e, s1); respond(e, s2); respond(e, s3);
        String ev = "/api/office/events/" + e.getId();

        // moderator adds instructions; invalid video link and student attempts are rejected
        mvc.perform(as(post(ev + "/instructions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"VIDEO\",\"urlOrText\":\"https://youtu.be/abc\"}"), mod)).andExpect(status().isOk());
        mvc.perform(as(post(ev + "/instructions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"NOTE\",\"urlOrText\":\"Bring gloves\"}"), mod)).andExpect(status().isOk());
        mvc.perform(as(post(ev + "/instructions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"VIDEO\",\"urlOrText\":\"javascript:alert(1)\"}"), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(post(ev + "/instructions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"NOTE\",\"urlOrText\":\"x\"}"), s1)).andExpect(status().isForbidden());

        // before allocation nobody can see details
        mvc.perform(as(get("/api/student/events/" + e.getId() + "/details"), s1)).andExpect(status().isForbidden());

        mvc.perform(as(post(ev + "/run-allocation"), mod)).andExpect(status().isOk());
        final Event ee = e;
        java.util.function.Function<ApplicationStatus, User> who = st -> java.util.stream.Stream.of(s1, s2, s3)
                .filter(u -> apps.findByEventAndStudent(ee, u).orElseThrow().getStatus() == st).findFirst().orElseThrow();
        User sel = who.apply(ApplicationStatus.SELECTED), wait = who.apply(ApplicationStatus.WAITLISTED), out = who.apply(ApplicationStatus.NOT_SELECTED);
        String details = "/api/student/events/" + e.getId() + "/details";
        assertEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(e, sel).orElseThrow().getStatus());

        mvc.perform(as(get(details), sel)).andExpect(status().isOk())
                .andExpect(jsonPath("$.whatsappLink").value("https://chat.whatsapp.com/secret-group"))
                .andExpect(jsonPath("$.instructions", hasSize(2)));
        // waitlisted, not selected, and non-applicants get nothing, and the secret never appears in their responses
        for (User u : new User[]{wait, out, stranger})
            mvc.perform(as(get(details), u)).andExpect(status().isForbidden())
                    .andExpect(content().string(not(containsString("secret-group"))));
        // the normal event list never carries the link or instructions for anyone
        mvc.perform(as(get("/api/student/events"), sel)).andExpect(content().string(not(containsString("secret-group"))));
        mvc.perform(as(get("/api/student/events"), wait)).andExpect(content().string(not(containsString("secret-group"))));

        // selected student declines -> waitlisted promoted and now sees the details
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"DECLINED\"}"), sel)).andExpect(status().isOk());
        mvc.perform(as(get(details), sel)).andExpect(status().isForbidden());
        mvc.perform(as(get(details), wait)).andExpect(status().isOk());

        // moderator-only management; students cannot list instructions via the office API
        mvc.perform(as(get(ev + "/instructions"), wait)).andExpect(status().isForbidden());
        mvc.perform(as(get(ev + "/instructions"), mod)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void nonHttpsWhatsappLinkIsRejected() throws Exception {
        User mod = user(Role.MODERATOR, false, 0);
        Instant s = Instant.now().plus(10, ChronoUnit.DAYS);
        String body = "{\"title\":\"x\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"v\",\"startAt\":\"" + s + "\",\"endAt\":\"" + s.plusSeconds(3600)
                + "\",\"applyDeadline\":\"" + s.minusSeconds(3600) + "\",\"capacity\":1,\"whatsappLink\":\"javascript:alert(1)\"}";
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body), mod)).andExpect(status().isBadRequest());
    }
}
