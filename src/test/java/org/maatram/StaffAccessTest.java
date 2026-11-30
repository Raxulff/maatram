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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "maatram.otp-min-interval-seconds=0")
@AutoConfigureMockMvc
class StaffAccessTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired JwtService jwt;
    @Autowired CollegeRepository collegeRepo;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private StudentProfile student(String college) {
        User u = user(Role.STUDENT);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName("S"); p.setCollege(college); p.setBranch("CSE"); p.setDegree("BE");
        p.setVerificationMode(VerificationMode.PHYSICAL); p.setStatus(ProfileStatus.PENDING);
        return profiles.save(p);
    }
    private Contribution contribution(User u) {
        Contribution c = new Contribution();
        c.setStudent(u); c.setTitle("t"); c.setDate(LocalDate.now()); c.setStatus(ContributionStatus.PENDING);
        return contributions.save(c);
    }
    private ResultActions login(String email, String password, String portal) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"portal\":\"" + portal + "\"}"));
    }
    private ResultActions create(User actor, String email, String password, String role, String college, String zone) throws Exception {
        String body = "{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"role\":\"" + role + "\""
                + (college == null ? "" : ",\"college\":\"" + college + "\"") + (zone == null ? "" : ",\"zone\":\"" + zone + "\"") + "}";
        return mvc.perform(as(post("/api/office/staff").contentType(MediaType.APPLICATION_JSON).content(body), actor));
    }

    @Test
    void officeCreatesOfficialsAndAnchorsAreScopedToTheirCollege() throws Exception {
        User office = user(Role.MODERATOR), plain = user(Role.STUDENT);
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String anchorEmail = "vels-" + tag + "@maatram.org", zoneEmail = "zone1-" + tag + "@maatram.org";
        String college = "Vels Engineering " + tag, zoneName = "Zone " + tag;

        // only the Office creates official accounts; there is no self-registration
        create(plain, anchorEmail, "longenough1", "ANCHOR", college, null).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/register/staff").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().is4xxClientError());
        create(office, anchorEmail, "short", "ANCHOR", college, null).andExpect(status().isBadRequest());
        create(office, anchorEmail, "longenough1", "ANCHOR", null, null).andExpect(status().isBadRequest());
        create(office, anchorEmail, "longenough1", "STUDENT", null, null).andExpect(status().isBadRequest());
        // the Office can add another Moderator (no college or zone needed); it signs in as the Office
        String modEmail = "mod-" + tag + "@maatram.org";
        create(office, modEmail, "longenough1", "MODERATOR", null, null).andExpect(status().isOk());
        login(modEmail, "longenough1", "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("MODERATOR"));
        mvc.perform(as(post("/api/office/staff/" + office.getId() + "/active?value=false"), office)).andExpect(status().isBadRequest());
        create(office, anchorEmail, "longenough1", "ANCHOR", college, null).andExpect(status().isOk());
        // one anchor per college, one in-charge per zone, unique login email
        create(office, "other-" + tag + "@maatram.org", "longenough1", "ANCHOR", "  " + college.toUpperCase() + " ", null).andExpect(status().isConflict());
        create(office, anchorEmail, "longenough1", "ANCHOR", "Another College " + tag, null).andExpect(status().isConflict());
        create(office, zoneEmail, "longenough1", "ZONE_INCHARGE", null, zoneName).andExpect(status().isOk());
        create(office, "z2-" + tag + "@maatram.org", "longenough1", "ZONE_INCHARGE", null, zoneName).andExpect(status().isConflict());

        // both sign in on the same officials page; neither can use the student sign-in
        login(anchorEmail, "longenough1", "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("ANCHOR"))
                .andExpect(jsonPath("$.user.college").value(college));
        login(zoneEmail, "longenough1", "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("ZONE_INCHARGE"));
        login(anchorEmail, "longenough1", "STUDENT").andExpect(status().isForbidden());
        // emailed-code (and Google) sign-in is for students only
        String otp = mvc.perform(post("/api/auth/otp/request").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + anchorEmail + "\"}"))
                .andReturn().getResponse().getContentAsString().replaceAll(".*\"devOtp\":\"(\\d+)\".*", "$1");
        mvc.perform(post("/api/auth/otp/verify").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + anchorEmail + "\",\"code\":\"" + otp + "\"}"))
                .andExpect(status().isForbidden());
        login(anchorEmail, "wrongwrong1", "ADMIN").andExpect(status().isUnauthorized());

        User anchor = users.findByEmail(anchorEmail).orElseThrow(), zone = users.findByEmail(zoneEmail).orElseThrow();

        // Office resets a password, can disable and re-enable an account
        mvc.perform(as(post("/api/office/staff/" + anchor.getId() + "/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"brandnewpass1\"}"), office)).andExpect(status().isOk());
        login(anchorEmail, "longenough1", "ADMIN").andExpect(status().isUnauthorized());
        login(anchorEmail, "brandnewpass1", "ADMIN").andExpect(status().isOk());
        mvc.perform(as(post("/api/office/staff/" + anchor.getId() + "/active?value=false"), office)).andExpect(status().isOk());
        login(anchorEmail, "brandnewpass1", "ADMIN").andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/staff/" + anchor.getId() + "/active?value=true"), office)).andExpect(status().isOk());
        login(anchorEmail, "brandnewpass1", "ADMIN").andExpect(status().isOk());
        mvc.perform(as(post("/api/office/staff/" + anchor.getId() + "/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"x\"}"), anchor)).andExpect(status().isForbidden());

        // an official can change their own password (needs the current one)
        mvc.perform(as(post("/api/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"current\":\"nope\",\"password\":\"mynewpassword1\"}"), anchor)).andExpect(status().isUnauthorized());
        mvc.perform(as(post("/api/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"current\":\"brandnewpass1\",\"password\":\"mynewpassword1\"}"), anchor)).andExpect(status().isOk());
        login(anchorEmail, "mynewpassword1", "ADMIN").andExpect(status().isOk());

        // anchor sees and decides only their own college
        StudentProfile mine = student("  " + college.toLowerCase() + "   "), other = student("Sathyabama University");
        mvc.perform(as(get("/api/moderator/profiles/pending"), anchor)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + mine.getId() + ")]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.id==" + other.getId() + ")]", hasSize(0)));
        mvc.perform(as(post("/api/moderator/profiles/" + other.getId() + "/verify"), anchor)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/moderator/profiles/" + mine.getId() + "/verify"), anchor)).andExpect(status().isOk());
        Contribution cMine = contribution(mine.getUser()), cOther = contribution(other.getUser());
        // previous (one-time) contributions are checked by the student's college anchor, never by the zone in-charge
        mvc.perform(as(get("/api/office/contributions/pending"), anchor)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + cMine.getId() + ")]", hasSize(1))).andExpect(jsonPath("$[?(@.id==" + cOther.getId() + ")]", hasSize(0)));
        mvc.perform(as(post("/api/office/contributions/" + cOther.getId() + "/reject").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"), anchor)).andExpect(status().isForbidden());
        collegeRepo.save(new College(college, zoneName));
        mvc.perform(as(get("/api/office/contributions/pending"), zone)).andExpect(jsonPath("$[?(@.id==" + cMine.getId() + ")]", hasSize(0)));
        mvc.perform(as(post("/api/office/contributions/" + cMine.getId() + "/verify"), zone)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/contributions/" + cMine.getId() + "/verify"), anchor)).andExpect(status().isOk());
        // outside-volunteering claims go to the zone in-charge of the student's zone; the anchor does not decide them
        Contribution outMine = contribution(mine.getUser()); outMine.setKind(ContributionKind.OUTSIDE); contributions.save(outMine);
        Contribution outOther = contribution(other.getUser()); outOther.setKind(ContributionKind.OUTSIDE); contributions.save(outOther);
        mvc.perform(as(get("/api/office/contributions/pending"), anchor)).andExpect(jsonPath("$[?(@.id==" + outMine.getId() + ")]", hasSize(0)));
        mvc.perform(as(get("/api/office/contributions/pending"), zone)).andExpect(jsonPath("$[?(@.id==" + outMine.getId() + ")]", hasSize(1)));
        mvc.perform(as(post("/api/office/contributions/" + outMine.getId() + "/verify"), anchor)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/contributions/" + outOther.getId() + "/verify"), zone)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/contributions/" + outMine.getId() + "/verify"), zone)).andExpect(status().isOk());
        // the anchor's home tells them who is not ready for events and lets them send one reminder
        mvc.perform(as(get("/api/office/home"), anchor)).andExpect(status().isOk()).andExpect(jsonPath("$.notReady").isNumber()).andExpect(jsonPath("$.upcomingEvents").isArray());
        mvc.perform(as(post("/api/office/remind-availability"), anchor)).andExpect(status().isOk()).andExpect(jsonPath("$.sent").isNumber());
        mvc.perform(as(post("/api/office/remind-availability"), anchor)).andExpect(status().isTooManyRequests());
        mvc.perform(as(post("/api/moderator/profiles/" + other.getId() + "/verify"), office)).andExpect(status().isOk());

        // a student whose profile is pending is told who to contact: the anchor of their college
        StudentProfile waiting = student(college);
        mvc.perform(as(get("/api/student/anchor"), waiting.getUser())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].email").value(anchorEmail));

        // zone in-charge: reads all students, records welfare and corrects data (with reason); cannot verify
        // a zone in-charge only sees students of their own zone (Sathyabama is not in it)
        mvc.perform(as(get("/api/office/students?search=Sathyabama"), zone)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + other.getId() + ")]", hasSize(0)));
        mvc.perform(as(get("/api/office/students?search=Sathyabama"), anchor)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + other.getId() + ")]", hasSize(0)));
        // a college typed slightly differently ("St." / extra spaces / capitals) is still the same college
        assertEquals(org.maatram.service.Names.key("St Joseph's Institute of Technology"), org.maatram.service.Names.key("  St. Joseph’s  Institute OF Technology "));
        assertEquals(org.maatram.service.Names.key("Loyola College of Arts & Science"), org.maatram.service.Names.key("Loyola College of Arts and Science"));
        // without a search every student of their own zone is listed, nobody else
        mvc.perform(as(get("/api/office/students"), zone)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + mine.getId() + ")]", hasSize(1))).andExpect(jsonPath("$[?(@.id==" + other.getId() + ")]", hasSize(0)));
        // a student's full profile, with their contributions, opens only for officials responsible for them
        mvc.perform(as(get("/api/office/students/" + mine.getId()), anchor)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(mine.getName())).andExpect(jsonPath("$.contributions").isArray()).andExpect(jsonPath("$.events").isArray());
        mvc.perform(as(get("/api/office/students/" + other.getId()), anchor)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/students/" + other.getId()), zone)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/students/" + other.getId()), office)).andExpect(status().isOk());
        // search matches every typed word in any order, ignoring case and extra spaces
        mvc.perform(as(get("/api/office/students").param("search", " SATHYABAMA  university "), office)).andExpect(jsonPath("$[?(@.id==" + other.getId() + ")]", hasSize(1)));
        mvc.perform(as(get("/api/office/students").param("search", "university sathyabama cse"), office)).andExpect(jsonPath("$[?(@.id==" + other.getId() + ")]", hasSize(1)));
        mvc.perform(as(get("/api/office/students").param("search", "sathyabama nomatch"), office)).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(as(get("/api/office/students"), mine.getUser())).andExpect(status().isForbidden());
        mvc.perform(as(put("/api/office/students/" + mine.getId() + "/welfare").contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Needs transport support\"}"), anchor)).andExpect(status().isForbidden());
        mvc.perform(as(put("/api/office/students/" + mine.getId() + "/welfare").contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Needs transport support\"}"), zone)).andExpect(status().isOk());
        mvc.perform(as(put("/api/office/students/" + mine.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"branch\":\"ECE\"}"), zone)).andExpect(status().isBadRequest());
        mvc.perform(as(put("/api/office/students/" + mine.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"branch\":\"ECE\",\"reason\":\"Typo in branch\"}"), zone)).andExpect(status().isOk());
        assertEquals("ECE", profiles.findById(mine.getId()).orElseThrow().getBranch());
        mvc.perform(as(post("/api/moderator/profiles/" + mine.getId() + "/verify"), zone)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/moderator/profiles/" + other.getId() + "/verify"), zone)).andExpect(status().isForbidden());   // profiles are the anchor's job

        // the welfare note is private to officials
        mvc.perform(as(get("/api/student/profile"), mine.getUser())).andExpect(status().isOk())
                .andExpect(jsonPath("$.welfareNote").doesNotExist());
    }
}
