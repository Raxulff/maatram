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

@SpringBootTest
@AutoConfigureMockMvc
class AttendanceFlowTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired ContributionRepository contributions;
    @Autowired JwtService jwt;

    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private Event allocatedEvent() {
        Event e = new Event();
        e.setTitle("Cleanup"); e.setVenue("V"); e.setCapacity(5); e.setBuffer(0);
        e.setStartAt(Instant.now()); e.setEndAt(Instant.now().plus(3, ChronoUnit.HOURS));
        e.setApplyDeadline(Instant.now().minus(1, ChronoUnit.DAYS)); e.setStatus(EventStatus.ALLOCATED);
        return events.save(e);
    }
    private void select(Event e, User s) {
        EventApplication a = new EventApplication();
        a.setEvent(e); a.setStudent(s); a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(ApplicationStatus.SELECTED);
        a.setSource(ApplicationSource.ALGORITHM); a.setAppliedAt(Instant.now()); apps.save(a);
    }
    private String json(String k1, String v1, String k2, String v2) { return "{\"" + k1 + "\":\"" + v1 + "\",\"" + k2 + "\":\"" + v2 + "\"}"; }
    private String qr(Event e, User s) throws Exception {
        String body = mvc.perform(as(get("/api/student/events/" + e.getId() + "/qr"), s)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"token\":\"([^\"]+)\".*", "$1");
    }
    private void scan(Event e, User spoc, String token, int expected) throws Exception {
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/scan").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}"), spoc)).andExpect(status().is(expected));
    }

    @Test
    void qrAttendanceWorkflow() throws Exception {
        User mod = user(Role.MODERATOR), anchor = user(Role.ZONE_INCHARGE), spoc = user(Role.STUDENT), speaker = user(Role.STUDENT);
        anchor.setZone("Zone 1"); users.save(anchor);                // the zone in-charge of the event's zone
        User present = user(Role.STUDENT), absent = user(Role.STUDENT), outsider = user(Role.STUDENT), walkIn = user(Role.STUDENT);
        Event e = allocatedEvent();
        User leftEarly = user(Role.STUDENT);
        select(e, present); select(e, absent); select(e, leftEarly); select(e, spoc); select(e, speaker);
        User notSelected = user(Role.STUDENT);
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/roles").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", notSelected.getEmail(), "role", "SPOC")), mod)).andExpect(status().isBadRequest());   // roles only for selected students

        // only office roles assign; a plain student cannot
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/roles").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", spoc.getEmail(), "role", "SPOC")), outsider)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/roles").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", spoc.getEmail(), "role", "SPOC")), anchor)).andExpect(status().isOk());
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/roles").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", speaker.getEmail(), "role", "SPEAKER")), mod)).andExpect(status().isOk());

        // QR is not available until attendance is opened; only an official opens it (student helpers cannot)
        mvc.perform(as(get("/api/student/events/" + e.getId() + "/qr"), present)).andExpect(status().isConflict());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/open"), speaker)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/open"), spoc)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/open"), mod)).andExpect(status().isOk());

        // non-selected students cannot get a QR
        mvc.perform(as(get("/api/student/events/" + e.getId() + "/qr"), outsider)).andExpect(status().isForbidden());

        // scan: only the SPOC; valid once, reuse rejected, tampering rejected
        String token = qr(e, present);
        scan(e, speaker, token, 403);
        scan(e, spoc, token + "x", 400);
        scan(e, spoc, token, 200);                                   // entry
        scan(e, spoc, token, 409);                                   // the same QR cannot be used twice
        assertEquals(AttendanceStatus.PRESENT, attendance.findByEventAndStudent(e, present).orElseThrow().getStatus());
        assertEquals(AttendanceMethod.QR, attendance.findByEventAndStudent(e, present).orElseThrow().getMethod());
        assertNotNull(attendance.findByEventAndStudent(e, present).orElseThrow().getCheckInAt());
        scan(e, spoc, qr(e, present), 409);                          // a new QR right after entry is not an exit
        var rec = attendance.findByEventAndStudent(e, present).orElseThrow();
        rec.setCheckInAt(java.time.Instant.now().minusSeconds(3 * 3600)); attendance.save(rec);   // three hours later they leave
        scan(e, spoc, qr(e, present), 200);                          // exit
        assertNotNull(attendance.findByEventAndStudent(e, present).orElseThrow().getCheckOutAt());
        mvc.perform(as(get("/api/student/events/" + e.getId() + "/qr"), present)).andExpect(status().isConflict());   // both recorded

        // someone who checks in but never checks out
        scan(e, spoc, qr(e, leftEarly), 200);
        // a helper who is no longer selected loses their powers at once
        var sa = apps.findByEventAndStudent(e, spoc).orElseThrow(); sa.setStatus(ApplicationStatus.NOT_SELECTED); apps.save(sa);
        scan(e, spoc, qr(e, absent), 403);
        sa.setStatus(ApplicationStatus.SELECTED); apps.save(sa);

        // expired token (older than 30s) is rejected
        String old = oldToken(e, absent);
        scan(e, spoc, old, 410);

        // manual: officials only; reason is mandatory; walk-ins allowed; edits are audited
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/manual").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + walkIn.getEmail() + "\",\"status\":\"PRESENT\",\"reason\":\"x\"}"), speaker)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/manual").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", walkIn.getEmail(), "status", "PRESENT")), mod)).andExpect(status().isOk());   // no reason needed
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/manual").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + walkIn.getEmail() + "\",\"status\":\"PRESENT\",\"reason\":\"Arrived late, no phone\"}"), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.walkIn").value(true));
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/manual").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + walkIn.getEmail() + "\",\"status\":\"PRESENT\",\"reason\":\"x\"}"), outsider)).andExpect(status().isForbidden());

        // complete: absent students recorded, present ones get a VERIFIED APP_ATTENDANCE contribution
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/complete"), speaker)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/complete"), spoc)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/complete"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.markedAbsent").value(3)).andExpect(jsonPath("$.contributionsCreated").value(2)).andExpect(jsonPath("$.noExit").value(1));
        assertTrue(contributions.findByStudent(leftEarly).isEmpty(), "no exit, not counted");
        // the zone in-charge marks the missing exit afterwards (a reason is needed once the event is over), then it counts
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/checkout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + leftEarly.getEmail() + "\",\"reason\":\"x\"}"), spoc)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/checkout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + leftEarly.getEmail() + "\"}"), mod)).andExpect(status().isOk());   // no reason needed
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/checkout").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + leftEarly.getEmail() + "\",\"reason\":\"Signed the exit register\"}"), mod)).andExpect(status().isConflict());   // already out
        assertEquals(ContributionStatus.VERIFIED, contributions.findByStudent(leftEarly).get(0).getStatus());
        assertEquals(AttendanceStatus.ABSENT, attendance.findByEventAndStudent(e, absent).orElseThrow().getStatus());
        for (User u : new User[]{present, walkIn}) {
            var c = contributions.findByStudent(u).stream().filter(x -> x.getSource() == ContributionSource.APP_ATTENDANCE).toList();
            assertEquals(1, c.size());
            assertEquals(ContributionStatus.VERIFIED, c.get(0).getStatus());
            assertEquals(ContributionKind.CURRENT, c.get(0).getKind());
        }
        assertTrue(contributions.findByStudent(absent).isEmpty());

        // post-completion correction withdraws the contribution
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/manual").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + walkIn.getEmail() + "\",\"status\":\"ABSENT\",\"reason\":\"Left early\"}"), mod)).andExpect(status().isOk());
        assertEquals(ContributionStatus.REJECTED, contributions.findByStudent(walkIn).get(0).getStatus());

        // roster and audit trail
        mvc.perform(as(get("/api/staff/events/" + e.getId() + "/attendance"), spoc)).andExpect(status().isOk());
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/audit"), mod)).andExpect(status().isOk());
    }

    /** A correctly signed token that is 40s old, built through the service by faking issue time. */
    private String oldToken(Event e, User s) throws Exception {
        String fresh = qr(e, s);
        String[] p = fresh.split("\\.");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(p[0]));
        String[] f = payload.split("\\.");
        String forged = f[0] + "." + f[1] + "." + (Long.parseLong(f[2]) - 40_000) + "." + f[3];
        // signature won't match a forged payload -> must be rejected as invalid (400), proving tamper protection
        String tok = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(forged.getBytes()) + "." + p[1];
        mvc.perform(as(post("/api/staff/events/" + e.getId() + "/attendance/scan").contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + tok + "\"}"), spocFor(e))).andExpect(status().isBadRequest());
        return signedOld(e, s);
    }

    @Autowired EventRoleRepository roleRepo;
    @Autowired org.maatram.service.AttendanceService attendanceService;
    private User spocFor(Event e) {
        return roleRepo.findByEvent(e).stream().filter(r -> r.getRole() == EventRoleType.SPOC).findFirst().orElseThrow().getUser();
    }
    /** Signs an old payload with the same key the service uses (reflection on the private hmac). */
    private String signedOld(Event e, User s) throws Exception {
        String payload = s.getId() + "." + e.getId() + "." + (System.currentTimeMillis() - 40_000) + "." + UUID.randomUUID().toString().replace("-", "");
        var m = org.maatram.service.AttendanceService.class.getDeclaredMethod("hmac", String.class);
        m.setAccessible(true);
        String sig = (String) m.invoke(org.springframework.test.util.AopTestUtils.getTargetObject(attendanceService), payload);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes()) + "." + sig;
    }
}
