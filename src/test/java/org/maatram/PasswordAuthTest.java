package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.Role;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "maatram.otp-min-interval-seconds=0")
@AutoConfigureMockMvc
class PasswordAuthTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired com.fasterxml.jackson.databind.ObjectMapper mapper;

    private String code(String email) throws Exception {
        String r = mvc.perform(post("/api/auth/otp/request").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return r.replaceAll(".*\"devOtp\":\"(\\d+)\".*", "$1");
    }
    private String json(String email, String code, String pw) {
        return "{\"email\":\"" + email + "\",\"code\":\"" + code + "\",\"password\":\"" + pw + "\"}";
    }
    private org.springframework.test.web.servlet.ResultActions login(String email, String pw, String portal) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + pw + "\",\"portal\":\"" + portal + "\"}"));
    }

    @Test
    void registerLoginResetFlow() throws Exception {
        String email = UUID.randomUUID() + "@t.local";
        // registration needs a valid emailed code and a long enough password
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(email, "000000", "longenough1")))
                .andExpect(status().isUnauthorized());
        String c = code(email);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(email, c, "short")))
                .andExpect(status().isBadRequest());
        c = code(email);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(email, c, "longenough1")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.user.role").value("STUDENT"));
        // password is stored hashed
        assertNotEquals("longenough1", users.findByEmail(email).orElseThrow().getPasswordHash());
        // cannot re-register an existing account
        String c2 = code(email);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(email, c2, "another-pass1")))
                .andExpect(status().isConflict());

        login(email, "longenough1", "STUDENT").andExpect(status().isOk()).andExpect(jsonPath("$.token").isNotEmpty());
        login(email, "wrong-password", "STUDENT").andExpect(status().isUnauthorized());
        // a student cannot use the administration portal
        login(email, "longenough1", "ADMIN").andExpect(status().isForbidden());

        // forgot password: code + new password; old password stops working
        mvc.perform(post("/api/auth/password/reset").contentType(MediaType.APPLICATION_JSON).content(json(email, "123456", "newpassword1")))
                .andExpect(status().isUnauthorized());
        String rc = code(email);
        mvc.perform(post("/api/auth/password/reset").contentType(MediaType.APPLICATION_JSON).content(json(email, rc, "newpassword1")))
                .andExpect(status().isOk());
        login(email, "longenough1", "STUDENT").andExpect(status().isUnauthorized());
        login(email, "newpassword1", "STUDENT").andExpect(status().isOk());
        // code is single-use
        mvc.perform(post("/api/auth/password/reset").contentType(MediaType.APPLICATION_JSON).content(json(email, rc, "third-password1")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void officialsUseAdminPortalOnly() throws Exception {
        String email = UUID.randomUUID() + "@t.local";
        User u = new User(email); u.setRole(Role.MODERATOR); users.save(u);
        String c = code(email);
        mvc.perform(post("/api/auth/password/reset").contentType(MediaType.APPLICATION_JSON).content(json(email, c, "adminpass123")))
                .andExpect(status().isOk());
        login(email, "adminpass123", "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("MODERATOR"));
        login(email, "adminpass123", "STUDENT").andExpect(status().isForbidden());
    }

    @Test
    void lockoutAfterRepeatedFailuresAndOtpGuessLimit() throws Exception {
        String email = UUID.randomUUID() + "@t.local";
        String c = code(email);
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(json(email, c, "longenough1"))).andExpect(status().isOk());
        for (int i = 0; i < 5; i++) login(email, "bad-password-" + i, "STUDENT").andExpect(status().isUnauthorized());
        login(email, "longenough1", "STUDENT").andExpect(status().isTooManyRequests());

        // OTP burns after 5 wrong guesses, even if the right code is then supplied
        String other = UUID.randomUUID() + "@t.local";
        String real = code(other);
        String wrong = real.equals("111111") ? "222222" : "111111";
        for (int i = 0; i < 5; i++)
            mvc.perform(post("/api/auth/otp/verify").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + other + "\",\"code\":\"" + wrong + "\"}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/otp/verify").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + other + "\",\"code\":\"" + real + "\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void passwordHashNeverLeaksAndConfigIsPublic() throws Exception {
        mvc.perform(get("/api/auth/config")).andExpect(status().isOk()).andExpect(jsonPath("$.googleClientId").exists());
        mvc.perform(get("/api/office/events")).andExpect(status().is4xxClientError());
        // JSON view of a user entity never includes the hash
        var om = mapper;
        User u = new User("x@y.z"); u.setPasswordHash("secret-hash");
        assertThat(om.writeValueAsString(u), not(containsString("secret-hash")));
    }

    private static void assertThat(String actual, org.hamcrest.Matcher<String> m) { org.hamcrest.MatcherAssert.assertThat(actual, m); }
}
