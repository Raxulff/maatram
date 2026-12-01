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
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Everyone except the office can delete their own account; the sign-in stops working at once. */
@SpringBootTest
@AutoConfigureMockMvc
class AccountDeleteTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired JwtService jwt;

    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u, String token) { return b.header("Authorization", "Bearer " + token); }

    @Test
    void studentAndOfficialsCanDeleteButNotTheOffice() throws Exception {
        User st = user(Role.STUDENT);
        StudentProfile p = new StudentProfile(); p.setUser(st); p.setName("Meena R"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setPhone("9876543210");
        p.setStatus(ProfileStatus.VERIFIED); profiles.save(p);
        String tok = jwt.createToken(st.getId(), st.getEmail());

        // a confirmation is required
        mvc.perform(as(post("/api/me/delete").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"yes\"}"), st, tok)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/me/delete").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"DELETE\"}"), st, tok)).andExpect(status().isOk());
        // the old sign-in no longer works, and the personal details are gone
        mvc.perform(as(get("/api/me"), st, tok)).andExpect(status().is4xxClientError());
        StudentProfile after = profiles.findById(p.getId()).orElseThrow();
        assertEquals("Deleted account", after.getName()); assertNull(after.getPhone());
        assertTrue(users.findById(st.getId()).orElseThrow().getEmail().endsWith("@deleted.maatram.invalid"));

        // an anchor can delete their account
        User anchor = user(Role.ANCHOR);
        mvc.perform(as(post("/api/me/delete").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"DELETE\"}"), anchor, jwt.createToken(anchor.getId(), anchor.getEmail())))
                .andExpect(status().isOk());
        // the office cannot
        User mod = user(Role.MODERATOR);
        mvc.perform(as(post("/api/me/delete").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"DELETE\"}"), mod, jwt.createToken(mod.getId(), mod.getEmail())))
                .andExpect(status().isForbidden());
    }

    @Test
    void officialsSetTheNameAndPhoneTheirStudentsSee() throws Exception {
        User anchor = user(Role.ANCHOR);
        String tok = jwt.createToken(anchor.getId(), anchor.getEmail());
        mvc.perform(as(put("/api/me/contact").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Priya\",\"phone\":\"12\"}"), anchor, tok)).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/me/contact").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Priya\",\"phone\":\"98765 43210\"}"), anchor, tok))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("9876543210")).andExpect(jsonPath("$.name").value("Priya"));
    }
}
