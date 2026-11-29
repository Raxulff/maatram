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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class OfficialProfileTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired EventRepository events;
    @Autowired JwtService jwt;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private Event event(User creator) {
        Event e = new Event();
        e.setTitle("E"); e.setVenue("V"); e.setCapacity(5); e.setBuffer(0);
        e.setStartAt(Instant.now().plus(10, ChronoUnit.DAYS)); e.setEndAt(Instant.now().plus(11, ChronoUnit.DAYS));
        e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS)); e.setCreatedBy(creator.getId());
        return events.save(e);
    }

    @Test
    void profileStaysEmptyUntilSavedThenShowsDetailsAndEventCount() throws Exception {
        User mod = user(Role.MODERATOR), other = user(Role.MODERATOR), student = user(Role.STUDENT);

        // nothing is shown before the moderator saves their profile
        mvc.perform(as(get("/api/me/official-profile"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.name").doesNotExist())
                .andExpect(jsonPath("$.eventsOrganised").doesNotExist());

        // every field is required
        mvc.perform(as(put("/api/me/official-profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Rahul\",\"college\":\"\",\"degree\":\"BE\",\"course\":\"CSE\",\"jobTitle\":\"\",\"company\":\"\"}"), mod))
                .andExpect(status().isBadRequest());

        event(mod); event(mod); event(other);
        mvc.perform(as(put("/api/me/official-profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Rahul\",\"college\":\"Anna University\",\"degree\":\"BE\",\"course\":\"CSE\"}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.name").value("Rahul")).andExpect(jsonPath("$.eventsOrganised").value(2))
                // no job entered: the job fields are not in the response at all (nothing to show as null)
                .andExpect(jsonPath("$.jobTitle").doesNotExist()).andExpect(jsonPath("$.company").doesNotExist());
        // job role and company are optional and can be added later
        mvc.perform(as(put("/api/me/official-profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Rahul\",\"college\":\"Anna University\",\"degree\":\"BE\",\"course\":\"CSE\",\"jobTitle\":\"Full Stack Developer\",\"company\":\"Infosys\"}"), mod))
                .andExpect(jsonPath("$.jobTitle").value("Full Stack Developer")).andExpect(jsonPath("$.company").value("Infosys"));
        // clearing them in Settings removes them again
        mvc.perform(as(put("/api/me/official-profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Rahul\",\"college\":\"Anna University\",\"degree\":\"BE\",\"course\":\"CSE\",\"jobTitle\":\"  \",\"company\":\"\"}"), mod))
                .andExpect(jsonPath("$.jobTitle").doesNotExist()).andExpect(jsonPath("$.company").doesNotExist());
        mvc.perform(as(get("/api/me/official-profile"), mod)).andExpect(jsonPath("$.college").value("Anna University"))
                .andExpect(jsonPath("$.glance.students").isNumber()).andExpect(jsonPath("$.glance.events").isNumber())
                .andExpect(jsonPath("$.memberSince").isNotEmpty()).andExpect(jsonPath("$.recent").doesNotExist());
        // the profile can be cleared again, which hides everything like before
        mvc.perform(as(delete("/api/me/official-profile"), other)).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false));
        mvc.perform(as(delete("/api/me/official-profile"), mod)).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false)).andExpect(jsonPath("$.glance").doesNotExist());
        mvc.perform(as(put("/api/me/official-profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Rahul\",\"college\":\"Anna University\",\"degree\":\"BE\",\"course\":\"CSE\"}"), mod)).andExpect(status().isOk());

        // it is private to the person, and students have no official profile
        mvc.perform(as(get("/api/me/official-profile"), other)).andExpect(jsonPath("$.saved").value(false));
        mvc.perform(as(get("/api/me/official-profile"), student)).andExpect(status().isForbidden());
        mvc.perform(as(put("/api/me/official-profile").contentType(MediaType.APPLICATION_JSON).content("{}"), student)).andExpect(status().isForbidden());
    }
}
