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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The office fully edits and deletes other accounts; only the office renames a volunteering. */
@SpringBootTest
@AutoConfigureMockMvc
class ModeratorManageTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired JwtService jwt;

    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) { return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail())); }
    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder b, String body) { return b.contentType(MediaType.APPLICATION_JSON).content(body); }

    @Test
    void officeEditsAndDeletesAccounts() throws Exception {
        User mod = user(Role.MODERATOR), zone = user(Role.ZONE_INCHARGE);
        zone.setZone("Zone 1"); users.save(zone);
        User st = user(Role.STUDENT);
        StudentProfile p = new StudentProfile(); p.setUser(st); p.setName("Old Name"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setStatus(ProfileStatus.VERIFIED); p = profiles.save(p);

        // the office edits everything about a student, no reason needed
        String newEmail = "fixed." + UUID.randomUUID() + "@t.local";
        mvc.perform(as(json(put("/api/office/students/" + p.getId()), "{\"name\":\"New Name\",\"phone\":\"98765 43210\",\"batchStart\":2024,\"batchEnd\":2028,\"email\":\"" + newEmail + "\"}"), mod)).andExpect(status().isOk());
        StudentProfile after = profiles.findById(p.getId()).orElseThrow();
        assertEquals("New Name", after.getName()); assertEquals("9876543210", after.getPhone()); assertEquals(2028, after.getBatchEnd());
        assertEquals(newEmail, users.findById(st.getId()).orElseThrow().getEmail());
        // a zone in-charge still needs a reason and cannot delete
        mvc.perform(as(json(post("/api/office/students/" + p.getId() + "/delete"), "{\"confirm\":\"DELETE\"}"), zone)).andExpect(status().isForbidden());

        // the office edits an official
        mvc.perform(as(json(put("/api/office/staff/" + zone.getId()), "{\"name\":\"Priya\",\"phone\":\"9000011111\",\"zone\":\"Zone 2\"}"), mod)).andExpect(status().isOk());
        User z = users.findById(zone.getId()).orElseThrow();
        assertEquals("Priya", z.getOfficialName()); assertEquals("Zone 2", z.getZone());

        // deleting needs DELETE typed, then works for students and officials
        mvc.perform(as(json(post("/api/office/students/" + p.getId() + "/delete"), "{\"confirm\":\"yes\"}"), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(json(post("/api/office/students/" + p.getId() + "/delete"), "{\"confirm\":\"DELETE\"}"), mod)).andExpect(status().isOk());
        assertTrue(users.findById(st.getId()).orElseThrow().getEmail().endsWith("@deleted.maatram.invalid"));
        mvc.perform(as(json(post("/api/office/staff/" + zone.getId() + "/delete"), "{\"confirm\":\"DELETE\"}"), mod)).andExpect(status().isOk());
        assertEquals("DELETED", users.findById(zone.getId()).orElseThrow().getStaffStatus());
        // the office cannot delete itself
        mvc.perform(as(json(post("/api/office/staff/" + mod.getId() + "/delete"), "{\"confirm\":\"DELETE\"}"), mod)).andExpect(status().isBadRequest());
    }

    @Test
    void onlyTheOfficeRenamesAVolunteering() throws Exception {
        User mod = user(Role.MODERATOR), zone = user(Role.ZONE_INCHARGE);
        zone.setZone("Zone 1"); users.save(zone);
        Instant start = Instant.now().plus(10, ChronoUnit.DAYS);
        String body = "{\"title\":\"%s\",\"venue\":\"Adyar\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"zone\":\"Zone 1\",\"startAt\":\"" + start + "\",\"capacity\":5}";
        String res = mvc.perform(as(json(post("/api/office/events"), body.formatted("Palm drive")), zone)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(res.replaceAll(".*\"id\":(\\d+).*", "$1"));
        mvc.perform(as(json(put("/api/office/events/" + id), body.formatted("Renamed by zone")), zone)).andExpect(status().isForbidden());
        mvc.perform(as(json(put("/api/office/events/" + id), body.formatted("Palm drive")), zone)).andExpect(status().isOk());      // other edits still fine
        mvc.perform(as(json(put("/api/office/events/" + id), body.formatted("Palm seed drive, Adyar")), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Palm seed drive, Adyar"));
    }
}
