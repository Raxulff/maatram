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
class OnboardingFlowTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JwtService jwt;
    @Autowired org.springframework.context.ApplicationContext ctx;

    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private String body(String type, String details) {
        return "{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"Anna University\""
                + (type == null ? "" : ",\"volunteeringType\":\"" + type + "\"")
                + (details == null ? "" : ",\"details\":" + details) + "}";
    }
    private org.springframework.test.web.servlet.ResultActions send(User u, String type, String details) throws Exception {
        return mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON).content(body(type, details)), u));
    }

    @Test
    void volunteeringDetailsAreValidatedPerType() throws Exception {
        // the volunteering question is no longer part of the form: a profile can be created without it
        send(user(Role.STUDENT), null, null).andExpect(status().isOk());

        // palm seed plantation: at least one area, each with a seed count
        send(user(Role.STUDENT), "PALM_SEED", "{\"areas\":[]}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "PALM_SEED", "{\"areas\":[{\"area\":\"MUMBAI\",\"seeds\":5}]}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "PALM_SEED", "{\"areas\":[{\"area\":\"CHENNAI\",\"seeds\":0}]}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "PALM_SEED", "{\"areas\":[{\"area\":\"CHENNAI\",\"seeds\":5},{\"area\":\"CHENNAI\",\"seeds\":6}]}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "PALM_SEED", "{\"areas\":[{\"area\":\"CHENNAI\",\"seeds\":120},{\"area\":\"MEDAVAKKAM\",\"seeds\":80}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.volunteeringType").value("PALM_SEED"))
                .andExpect(jsonPath("$.volunteeringDetails", containsString("\"seeds\":120")))
                .andExpect(jsonPath("$.volunteeringDetails", containsString("MEDAVAKKAM")));

        // school visit: school name and a valid, non-future date
        send(user(Role.STUDENT), "SCHOOL_VISIT", "{\"schoolName\":\"\",\"date\":\"2025-01-10\"}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "SCHOOL_VISIT", "{\"schoolName\":\"GHS Adyar\",\"date\":\"2999-01-10\"}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "SCHOOL_VISIT", "{\"schoolName\":\"GHS Adyar\",\"date\":\"not-a-date\"}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "SCHOOL_VISIT", "{\"schoolName\":\"GHS Adyar\",\"date\":\"2025-01-10\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.volunteeringDetails", containsString("GHS Adyar")));

        // SPOC: college and year
        send(user(Role.STUDENT), "SPOC", "{\"college\":\"Vels\"}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "SPOC", "{\"college\":\"Vels\",\"year\":\"abc\"}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "SPOC", "{\"college\":\"Vels\",\"year\":2025}").andExpect(status().isOk());

        // other volunteering: both the name and the description are required
        send(user(Role.STUDENT), "OTHER", "{\"name\":\"Blood camp\"}").andExpect(status().isBadRequest());
        send(user(Role.STUDENT), "OTHER", "{\"name\":\"Blood camp\",\"description\":\"Helped with registration\"}")
                .andExpect(status().isOk());
    }

    @Test
    void onboardingThenAnchorVerificationUnlocksEvents() throws Exception {
        User student = user(Role.STUDENT), other = user(Role.STUDENT), mod = user(Role.MODERATOR);

        mvc.perform(as(get("/api/student/events"), student)).andExpect(status().isForbidden());
        send(student, "OTHER", "{\"name\":\"Tree care\",\"description\":\"Watered saplings weekly\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
        // one-time form
        send(student, "SPOC", "{\"college\":\"Vels\",\"year\":2025}").andExpect(status().isConflict());

        // still locked while pending; students only see their own profile
        mvc.perform(as(get("/api/student/events"), student)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/student/profile"), other)).andExpect(status().isNotFound());

        // the queue shows the volunteering; students cannot open it
        mvc.perform(as(get("/api/moderator/profiles/pending"), student)).andExpect(status().isForbidden());
        String queue = mvc.perform(as(get("/api/moderator/profiles/pending"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.name=='Asha')].volunteeringType", hasItem("OTHER")))
                .andReturn().getResponse().getContentAsString();
        String id = queue.replaceAll(".*\"id\":(\\d+),\"user\".*\"name\":\"Asha\".*", "$1");
        mvc.perform(as(post("/api/moderator/profiles/" + id + "/verify"), mod)).andExpect(status().isOk());

        mvc.perform(as(get("/api/student/events"), student)).andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions edit(User u, String name, String college, String type, String details) throws Exception {
        return mvc.perform(as(put("/api/student/profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"" + college + "\",\"volunteeringType\":\"" + type + "\",\"details\":" + details + "}"), u));
    }

    @Autowired org.maatram.repository.StudentProfileRepository profileRepo;

    @Test
    void identityIsLockedAndPhoneEmailEditsAreOncePerWeek() throws Exception {
        User student = user(Role.STUDENT);
        String other = "{\"name\":\"Tree care\",\"description\":\"Watering\"}";
        edit(student, "Asha", "Anna University", "OTHER", other).andExpect(status().isNotFound());   // nothing to edit yet
        send(student, "OTHER", other).andExpect(status().isOk());

        // name, college, branch, degree can never be changed by the student
        edit(student, "Someone Else", "Anna University", "OTHER", other).andExpect(status().isForbidden());
        edit(student, "Asha", "Vels University", "OTHER", other).andExpect(status().isForbidden());

        // phone: first edit works, a second one within a week is refused with the next date
        mvc.perform(as(put("/api/student/profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"Anna University\",\"phone\":\"9876543210\"}"), student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("9876543210"));
        mvc.perform(as(put("/api/student/profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"Anna University\",\"phone\":\"9123456780\"}"), student))
                .andExpect(status().isTooManyRequests()).andExpect(status().reason(containsString("once a week")));
        // email shares the same weekly allowance
        mvc.perform(as(post("/api/student/email").contentType(MediaType.APPLICATION_JSON)
                .content("{\"newEmail\":\"new-" + UUID.randomUUID() + "@t.local\",\"code\":\"000000\"}"), student)).andExpect(status().isTooManyRequests());

        // after a week the allowance is back
        StudentProfile p = profileRepo.findByUser(student).orElseThrow();
        p.setLastEditedAt(java.time.Instant.now().minus(8, java.time.temporal.ChronoUnit.DAYS)); profileRepo.save(p);
        mvc.perform(as(put("/api/student/profile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"Anna University\",\"phone\":\"9123456780\"}"), student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.phone").value("9123456780"));

        // another student's profile is never touched
        User stranger = user(Role.STUDENT);
        edit(stranger, "Hacker", "X", "OTHER", other).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/student/profile"), student)).andExpect(jsonPath("$.name").value("Asha"));
    }

    @Test
    void emailChangeNeedsACodeSentToTheNewAddress() throws Exception {
        User student = user(Role.STUDENT), taken = user(Role.STUDENT);
        send(student, "OTHER", "{\"name\":\"x\",\"description\":\"y\"}").andExpect(status().isOk());
        // wrong code, already-used address and bad address are all refused
        mvc.perform(as(post("/api/student/email").contentType(MediaType.APPLICATION_JSON)
                .content("{\"newEmail\":\"fresh-" + UUID.randomUUID() + "@t.local\",\"code\":\"000000\"}"), student)).andExpect(status().isBadRequest());        // not 401: that would sign the student out
        mvc.perform(as(post("/api/student/email").contentType(MediaType.APPLICATION_JSON)
                .content("{\"newEmail\":\"" + taken.getEmail() + "\",\"code\":\"000000\"}"), student)).andExpect(status().isConflict());
        mvc.perform(as(post("/api/student/email").contentType(MediaType.APPLICATION_JSON)
                .content("{\"newEmail\":\"not-an-email\",\"code\":\"000000\"}"), student)).andExpect(status().isBadRequest());
    }

    @Test
    void batchYearsAreChecked() throws Exception {
        String base = "{\"name\":\"Asha\",\"degree\":\"BE\",\"branch\":\"CSE\",\"college\":\"Anna University\"";
        int year = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).getYear();
        // a joining year too far back or in the future is refused when only the joining year is given
        for (String bad : new String[]{",\"batchStart\":2028,\"batchEnd\":2024", ",\"batchStart\":2024,\"batchEnd\":2040",
                ",\"batchStart\":" + (year - 7), ",\"batchStart\":" + (year + 2)})
            mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON).content(base + bad + "}"), user(Role.STUDENT)))
                    .andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON).content(base + ",\"batchStart\":2024,\"batchEnd\":2028}"), user(Role.STUDENT)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.batchStart").value(2024)).andExpect(jsonPath("$.batchEnd").value(2028));
    }

    @Test
    void onlyTheJoiningYearIsNeeded() throws Exception {
        int year = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).getYear() - 1;
        String[][] cases = {{"B.E.", "false", "4"}, {"b sc", "false", "3"}, {"MBA", "false", "2"}, {"B.Arch", "false", "5"},
                {"B.E.", "true", "3"}, {"Some new course", "false", "4"}};
        for (String[] c : cases)
            mvc.perform(as(post("/api/student/profile").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Asha\",\"degree\":\"" + c[0] + "\",\"branch\":\"CSE\",\"college\":\"Anna University\",\"batchStart\":" + year + ",\"lateral\":" + c[1] + "}"),
                            user(Role.STUDENT)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.batchEnd").value(year + Integer.parseInt(c[2])));
    }

    @Test
    void courseCatalogAndCollegesArePublic() throws Exception {
        mvc.perform(get("/api/catalog/courses")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.degree=='B.E.')].years", hasItem(4)))
                .andExpect(jsonPath("$[?(@.degree=='B.Sc')].years", hasItem(3)))
                .andExpect(jsonPath("$[?(@.degree=='MBA')].years", hasItem(2)))
                .andExpect(jsonPath("$[?(@.degree=='B.E.')].branches[*]", hasItem("Computer Science and Engineering")))
                .andExpect(jsonPath("$.length()").value(18));
        mvc.perform(get("/api/colleges")).andExpect(status().isOk());
    }

    @Test
    void profileCountsOnlyAnchorAcceptedContributions() throws Exception {
        User student = user(Role.STUDENT), mod = user(Role.MODERATOR);
        send(student, null, null).andExpect(status().isOk());
        String body = "{\"title\":\"Plantation\",\"description\":\"Planted\",\"date\":\"2025-01-10\",\"kind\":\"PREVIOUS\",\"category\":\"PALM_SEED\"}";
        String saved = mvc.perform(as(post("/api/student/contributions").contentType(MediaType.APPLICATION_JSON).content(body), student))
                .andExpect(status().isOk()).andExpect(jsonPath("$.category").value("PALM_SEED")).andReturn().getResponse().getContentAsString();
        String cid = saved.replaceAll(".*?\"id\":(\\d+).*", "$1");
        // previous contributions are sent once: a second one is refused
        String second = "{\"title\":\"School visit\",\"description\":\"Taught\",\"date\":\"2025-02-10\",\"kind\":\"PREVIOUS\",\"category\":\"SCHOOL_VISIT\"}";
        mvc.perform(as(post("/api/student/contributions").contentType(MediaType.APPLICATION_JSON).content(second), student)).andExpect(status().isConflict());
        // pending: nothing is counted yet
        mvc.perform(as(get("/api/student/dashboard"), student)).andExpect(jsonPath("$.categoryCounts.PALM_SEED").value(0));
        mvc.perform(as(post("/api/office/contributions/" + cid + "/verify"), mod)).andExpect(status().isOk());
        mvc.perform(as(get("/api/student/dashboard"), student)).andExpect(jsonPath("$.categoryCounts.PALM_SEED").value(1))
                .andExpect(jsonPath("$.categoryCounts.SCHOOL_VISIT").value(0));
    }
}
