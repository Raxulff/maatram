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
class ReportsAndNotificationsTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired NotificationRepository notifications;
    @Autowired JwtService jwt;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private StudentProfile student(String name, String college, ProfileStatus st) {
        User u = user(Role.STUDENT);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName(name); p.setCollege(college); p.setBranch("CSE"); p.setDegree("BE"); p.setStatus(st);
        p.setVolunteeringType(VolunteeringType.PALM_SEED);
        p.setVolunteeringDetails("{\"areas\":[{\"area\":\"CHENNAI\",\"seeds\":40}]}");
        return profiles.save(p);
    }

    @Test
    void notificationsReachTheRightPeopleAndStayPrivate() throws Exception {
        User mod = user(Role.MODERATOR);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        User anchor = user(Role.ANCHOR); anchor.setCollege("College " + tag); users.save(anchor);
        User otherAnchor = user(Role.ANCHOR); otherAnchor.setCollege("Elsewhere " + tag); users.save(otherAnchor);

        // a new student profile in the anchor's college notifies that anchor only
        User s = user(Role.STUDENT);
        mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"college  " + tag + "\",\"volunteeringType\":\"OTHER\","
                        + "\"details\":{\"name\":\"Tree care\",\"description\":\"Watering\"}}"), s)).andExpect(status().isOk());
        mvc.perform(as(get("/api/notifications/unread-count"), anchor)).andExpect(jsonPath("$.unread").value(1));
        mvc.perform(as(get("/api/notifications/unread-count"), otherAnchor)).andExpect(jsonPath("$.unread").value(0));

        // verifying notifies the student
        Long pid = profiles.findByUser(s).orElseThrow().getId();
        mvc.perform(as(post("/api/moderator/profiles/" + pid + "/verify"), anchor)).andExpect(status().isOk());
        mvc.perform(as(get("/api/notifications"), s)).andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[0].type").value("PROFILE_VERIFIED"));

        // publishing an event tells verified students
        Event e = new Event();
        e.setTitle("Cleanup " + tag); e.setVenue("Beach"); e.setCapacity(5); e.setBuffer(1);
        e.setStartAt(Instant.now().plus(10, ChronoUnit.DAYS)); e.setEndAt(Instant.now().plus(11, ChronoUnit.DAYS));
        e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS)); e.setCreatedBy(mod.getId());
        e = events.save(e);
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/publish"), mod)).andExpect(status().isOk());
        assertTrue(notifications.findByUserIdOrderByIdDesc(s.getId()).stream().anyMatch(n -> n.getType().equals("EVENT_PUBLISHED")));

        // reading: own notifications only; mark one, then all
        Long mine = notifications.findByUserIdOrderByIdDesc(s.getId()).get(0).getId();
        mvc.perform(as(post("/api/notifications/" + mine + "/read"), otherAnchor)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/notifications/" + mine + "/read"), s)).andExpect(status().isOk());
        mvc.perform(as(post("/api/notifications/read-all"), s)).andExpect(status().isOk());
        mvc.perform(as(get("/api/notifications/unread-count"), s)).andExpect(jsonPath("$.unread").value(0));
    }

    @Test
    void reportsAreOfficeOnlyAndCsvIsSafe() throws Exception {
        User mod = user(Role.MODERATOR), anchor = user(Role.ANCHOR), student = user(Role.STUDENT);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        student("=HYPERLINK(\"http://evil\")" + tag, "Vels " + tag, ProfileStatus.VERIFIED);
        student("Ravi", "Vels  " + tag.toUpperCase(), ProfileStatus.PENDING);

        for (String path : new String[]{"overview", "events", "colleges", "events.csv", "students.csv", "colleges.csv"}) {
            mvc.perform(as(get("/api/office/reports/" + path), anchor)).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/office/reports/" + path), student)).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/office/reports/" + path), mod)).andExpect(status().isOk());
        }
        mvc.perform(as(get("/api/office/reports/overview"), mod))
                .andExpect(jsonPath("$.students.total", greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.palmSeedsByArea.CHENNAI", greaterThanOrEqualTo(80)));
        // the same college typed two ways is one row
        mvc.perform(as(get("/api/office/reports/colleges"), mod))
                .andExpect(jsonPath("$[?(@.college=='Vels " + tag + "')].students", hasItem(2)));

        String csv = mvc.perform(as(get("/api/office/reports/students.csv"), mod)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andReturn().getResponse().getContentAsString();
        // formulas are neutralised and quotes escaped
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil\"\")" + tag + "\""), csv);
        assertFalse(csv.contains("\"=HYPERLINK"));
    }
}
