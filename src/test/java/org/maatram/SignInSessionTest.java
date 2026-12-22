package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.UserRepository;
import org.maatram.security.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:signin;DB_CLOSE_DELAY=-1", "maatram.seed-demo=false", "maatram.seed-students=false", "maatram.automation.enabled=false"})
@AutoConfigureMockMvc
class SignInSessionTest {
    @Autowired MockMvc mvc;
    @Autowired JwtService jwt;
    @SpyBean UserRepository users;

    @Test void aWakingDatabaseNeverLooksLikeABadSignIn() throws Exception {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        String bearer = "Bearer " + jwt.createToken(u.getId(), u.getEmail());
        // no sign-in or a broken one: 401, so the page asks to sign in again
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", "Bearer broken")).andExpect(status().isUnauthorized());
        // the database does not answer yet: 503, so the page waits and keeps the sign-in
        doThrow(new DataAccessResourceFailureException("waking")).when(users).findById(any());
        mvc.perform(get("/api/me").header("Authorization", bearer)).andExpect(status().isServiceUnavailable());
        reset(users);
        mvc.perform(get("/api/me").header("Authorization", bearer)).andExpect(status().isOk());
    }
}
