package org.maatram;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.maatram.model.Role;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "maatram.seed-dir=target/test-seed")
@AutoConfigureMockMvc
class OfficialSeedTest {
    @Autowired UserRepository users;
    @Autowired MockMvc mvc;

    @BeforeAll
    static void writeSeedFile() throws Exception {
        Files.createDirectories(Path.of("target/test-seed"));
        Files.writeString(Path.of("target/test-seed/officials.csv"),
                "role,email,password,college,zone\n"
              + "ANCHOR,anchor.seedtest@maatram.org,Pw7kmnQr3x,Seed Test College,Zone 9\n"
              + "ANCHOR,anchor.second@maatram.org,Pw7kmnQr3y,seed  test college,Zone 9\n"
              + "MODERATOR,moderator.seedtest@maatram.org,Pw7kmnQr3z,,\n"
              + "MODERATOR,hashed.seedtest@maatram.org," + new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("Hashed9pw") + ",,\n");
    }

    @Test
    void anchorsAndModeratorsFromTheSeedFileCanSignInAndTheCollegeKeepsOneAnchor() throws Exception {
        User anchor = users.findByEmail("anchor.seedtest@maatram.org").orElseThrow();
        assertEquals(Role.ANCHOR, anchor.getRole());
        assertEquals("Seed Test College", anchor.getCollege());
        assertTrue(users.findByEmail("anchor.second@maatram.org").isEmpty(), "a college never gets a second anchor");
        assertEquals(Role.MODERATOR, users.findByEmail("moderator.seedtest@maatram.org").orElseThrow().getRole());
        assertNotEquals("Pw7kmnQr3x", anchor.getPasswordHash(), "passwords are stored hashed");

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"anchor.seedtest@maatram.org\",\"password\":\"Pw7kmnQr3x\",\"portal\":\"ADMIN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("ANCHOR")).andExpect(jsonPath("$.user.college").value("Seed Test College"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"moderator.seedtest@maatram.org\",\"password\":\"Pw7kmnQr3z\",\"portal\":\"ADMIN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("MODERATOR"));
    }

    @Test
    void aBcryptHashInTheSeedFileIsKeptSoTheOriginalPasswordSignsIn() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"hashed.seedtest@maatram.org\",\"password\":\"Hashed9pw\",\"portal\":\"ADMIN\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("MODERATOR"));
    }
}
