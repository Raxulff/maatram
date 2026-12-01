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
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class EventManagementTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired NotificationRepository notifications;
    @Autowired JwtService jwt;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private String body(String title, String link) {
        return "{\"title\":\"" + title + "\",\"description\":\"d\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"Adyar\",\"zone\":\"Zone 1, Zone 2\","
                + (link == null ? "" : "\"locationLink\":\"" + link + "\",")
                + "\"startAt\":\"" + Instant.now().plus(10, ChronoUnit.DAYS) + "\",\"endAt\":\"" + Instant.now().plus(11, ChronoUnit.DAYS)
                + "\",\"applyDeadline\":\"" + Instant.now().plus(5, ChronoUnit.DAYS) + "\",\"capacity\":10,\"buffer\":2}";
    }
    private Long create(User mod, String title) throws Exception {
        String r = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body(title, "https://maps.google.com/?q=adyar")), mod))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return Long.valueOf(r.replaceAll(".*?\"id\":(\\d+).*", "$1"));
    }

    @Test
    void moderatorCanEditDuplicateAnnounceAndDeleteEvents() throws Exception {
        User mod = user(Role.MODERATOR), student = user(Role.STUDENT);
        StudentProfile p = new StudentProfile();
        p.setUser(student); p.setName("N"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setStatus(ProfileStatus.VERIFIED); profiles.save(p);

        // the venue's map link is required and checked
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("Bad link", "javascript:alert(1)")), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("No link", null).replace("\"locationLink\":\"https://maps.app.goo.gl/venue\",", "")), mod)).andExpect(status().isBadRequest());
        Long id = create(mod, "Palm drive");

        // only the moderator manages events
        mvc.perform(as(delete("/api/office/events/" + id), student)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/events/" + id + "/duplicate"), student)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/events/" + id + "/announce").contentType(MediaType.APPLICATION_JSON).content("{\"audience\":\"ALL\",\"message\":\"x\"}"), student)).andExpect(status().isForbidden());

        // edit while open, and after publishing (students are told when the date or venue changes)
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), mod)).andExpect(status().isOk());
        mvc.perform(as(post("/api/student/events/" + id + "/respond").contentType(MediaType.APPLICATION_JSON).content("{\"response\":\"ACCEPTED\"}"), student)).andExpect(status().isOk());
        mvc.perform(as(put("/api/office/events/" + id).contentType(MediaType.APPLICATION_JSON).content(body("Palm drive", "https://maps.google.com/?q=new").replace("Adyar", "Besant Nagar")), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.venue").value("Besant Nagar"));
        assertTrue(notifications.findByUserIdOrderByIdDesc(student.getId()).stream().anyMatch(n -> n.getType().equals("EVENT_UPDATED")));

        // announcement: validated, and delivered to the right people only
        mvc.perform(as(post("/api/office/events/" + id + "/announce").contentType(MediaType.APPLICATION_JSON).content("{\"audience\":\"ALL\",\"message\":\"  \"}"), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/office/events/" + id + "/announce").contentType(MediaType.APPLICATION_JSON).content("{\"audience\":\"NOBODY\",\"message\":\"x\"}"), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/office/events/" + id + "/announce").contentType(MediaType.APPLICATION_JSON).content("{\"audience\":\"SELECTED\",\"message\":\"Bring gloves\"}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sent").value(0));
        mvc.perform(as(post("/api/office/events/" + id + "/announce").contentType(MediaType.APPLICATION_JSON).content("{\"audience\":\"ALL\",\"message\":\"Bring gloves\"}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sent").value(1));

        // duplicate gives a fresh draft
        String copy = mvc.perform(as(post("/api/office/events/" + id + "/duplicate"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.title").value("Copy of Palm drive")).andReturn().getResponse().getContentAsString();
        Long copyId = Long.valueOf(copy.replaceAll(".*?\"id\":(\\d+).*", "$1"));

        // delete: the applicant is told, everything attached to the event goes with it
        mvc.perform(as(delete("/api/office/events/" + id), mod)).andExpect(status().isOk());
        assertTrue(events.findById(id).isEmpty());
        assertTrue(apps.findAll().stream().noneMatch(a -> a.getEvent().getId().equals(id)));
        assertTrue(notifications.findByUserIdOrderByIdDesc(student.getId()).stream().anyMatch(n -> n.getType().equals("EVENT_CANCELLED")));
        mvc.perform(as(delete("/api/office/events/" + copyId), mod)).andExpect(status().isOk());
        mvc.perform(as(delete("/api/office/events/" + id), mod)).andExpect(status().isNotFound());

        // a running or finished event keeps its history
        Event done = new Event();
        done.setTitle("Done"); done.setVenue("V"); done.setCapacity(1); done.setBuffer(0); done.setStartAt(Instant.now().minus(2, ChronoUnit.DAYS));
        done.setEndAt(Instant.now().minus(1, ChronoUnit.DAYS)); done.setApplyDeadline(Instant.now().minus(3, ChronoUnit.DAYS)); done.setStatus(EventStatus.COMPLETED);
        done = events.save(done);
        mvc.perform(as(delete("/api/office/events/" + done.getId()), mod)).andExpect(status().isConflict());
        mvc.perform(as(put("/api/office/events/" + done.getId()).contentType(MediaType.APPLICATION_JSON).content(body("x", null)), mod)).andExpect(status().isConflict());
    }
}
