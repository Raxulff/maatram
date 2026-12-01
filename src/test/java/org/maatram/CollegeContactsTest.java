package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.UserRepository;
import org.maatram.security.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class CollegeContactsTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }

    @Test
    void participatingCollegesAreLoadedWithTheirFourZones() throws Exception {
        User student = user(Role.STUDENT);
        mvc.perform(as(get("/api/colleges"), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name=='Velammal Engineering College')].zone", hasItem("Zone 1")))
                .andExpect(jsonPath("$[?(@.name=='J.J.College of Engineering and Technology')].zone", hasItem("Zone 2")))
                .andExpect(jsonPath("$[?(@.name=='Jeppiaar University')].zone", hasItem("Zone 3")))
                .andExpect(jsonPath("$[?(@.name=='Sathyabama Institute of Science and Technology - Chennai')].zone", hasItem("Zone 4")))
                .andExpect(jsonPath("$[?(@.zone=='Zone 4')]", hasSize(2)));
    }

    @Test
    void contactsFollowTheChosenCollege() throws Exception {
        User office = user(Role.MODERATOR), student = user(Role.STUDENT), stranger = user(Role.STUDENT);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String college = "Vels College " + tag, zone = "Zone " + tag;

        // only the Office maintains the college list; everyone signed in can read it
        mvc.perform(as(post("/api/office/colleges").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + college + "\",\"zone\":\"" + zone + "\"}"), student)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/colleges").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\",\"zone\":\"Z\"}"), office)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/office/colleges").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + college + "\",\"zone\":\"" + zone + "\"}"), office)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/colleges").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"  " + college.toUpperCase() + " \",\"zone\":\"Other\"}"), office)).andExpect(status().isConflict());
        mvc.perform(as(get("/api/colleges"), student)).andExpect(jsonPath("$[?(@.name=='" + college + "')].zone", hasItem(zone)));

        // the anchor of that college and the in-charge of that zone are created by the Office
        User anchor = user(Role.ANCHOR); anchor.setCollege(college); anchor.setOfficialName("Priya Anchor"); users.save(anchor);
        User zic = user(Role.ZONE_INCHARGE); zic.setZone(zone); users.save(zic);

        // phone is checked
        String base = "{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"" + college + "\"";
        mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON).content(base + ",\"phone\":\"12345\"}"), stranger)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON).content(base + ",\"phone\":\"98765 43210\"}"), student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("9876543210"));

        // nothing to type: anchor, zone in-charge and zone come from the college
        mvc.perform(as(get("/api/student/contacts"), student)).andExpect(status().isOk())
                .andExpect(jsonPath("$.zone").value(zone))
                .andExpect(jsonPath("$.anchor.name").value("Priya Anchor"))      // students see the name and phone, not just an email
                .andExpect(jsonPath("$.zoneIncharge.email").value(zic.getEmail()));
        mvc.perform(as(get("/api/student/contacts"), stranger)).andExpect(status().isNotFound());
    }
}
