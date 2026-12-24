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
}
