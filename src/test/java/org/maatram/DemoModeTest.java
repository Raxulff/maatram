package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.College;
import org.maatram.repository.CollegeRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Try the demo: every role can look around, nothing can be saved. */
@SpringBootTest
@AutoConfigureMockMvc
class DemoModeTest {
    @Autowired MockMvc mvc;
    @Autowired CollegeRepository colleges;

    private String token(String role) throws Exception {
        String body = mvc.perform(post("/api/auth/demo").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"" + role + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void everyRoleCanLookButNotSave() throws Exception {
        if (colleges.findAll().stream().noneMatch(c -> c.getZone() != null)) { College c = new College(); c.setName("Demo Test College"); c.setZone("Zone 1"); colleges.save(c); }
        String st = token("STUDENT");
        mvc.perform(get("/api/me").header("Authorization", "Bearer " + st)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("STUDENT"));
        mvc.perform(get("/api/student/events").header("Authorization", "Bearer " + st)).andExpect(status().isOk());
        mvc.perform(put("/api/student/availability").header("Authorization", "Bearer " + st).contentType(MediaType.APPLICATION_JSON).content("{\"dates\":[]}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("Demo mode")));
        for (String role : new String[]{"ANCHOR", "ZONE_INCHARGE", "MODERATOR"}) {
            String t = token(role);
            mvc.perform(get("/api/me").header("Authorization", "Bearer " + t)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value(role));
            mvc.perform(post("/api/me/delete").header("Authorization", "Bearer " + t).contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":\"DELETE\"}"))
                .andExpect(status().isForbidden());
        }
        mvc.perform(post("/api/auth/demo").contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"HACKER\"}")).andExpect(status().isBadRequest());
    }
}
