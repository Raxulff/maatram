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
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AllocationFlowTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired NotificationRepository notifications;
    @Autowired AuditLogRepository audit;
    @Autowired JwtService jwt;

    private User user(Role role, ProfileStatus ps, int verifiedContributions) {
        User u = new User(UUID.randomUUID() + "@t.local");
        u.setRole(role);
        u = users.save(u);
        if (ps != null) {
            StudentProfile p = new StudentProfile();
            p.setUser(u); p.setName("N"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setYear(2); p.setStatus(ps);
            profiles.save(p);
        }
        for (int i = 0; i < verifiedContributions; i++) {
            Contribution c = new Contribution();
            c.setStudent(u); c.setTitle("t" + i); c.setDate(LocalDate.now()); c.setStatus(ContributionStatus.VERIFIED);
            contributions.save(c);
        }
        return u;
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private Event publishedEvent(User mod, int capacity, int buffer) {
        Event e = new Event();
        e.setTitle("E"); e.setVenue("V"); e.setCapacity(capacity); e.setBuffer(buffer);
        e.setStartAt(Instant.now().plus(10, ChronoUnit.DAYS)); e.setEndAt(Instant.now().plus(11, ChronoUnit.DAYS));
        e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS)); e.setStatus(EventStatus.PUBLISHED); e.setCreatedBy(mod.getId());
        return events.save(e);
    }
    private void respond(Event e, User s, String r) throws Exception {
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"" + r + "\"}"), s)).andExpect(status().isOk());
    }
    private ApplicationStatus st(Event e, User s) { return apps.findByEventAndStudent(e, s).orElseThrow().getStatus(); }
    private boolean notified(User u, String type) {
        return notifications.findByUserIdOrderByIdDesc(u.getId()).stream().anyMatch(n -> n.getType().equals(type));
    }

    @Test
    void allocationWaitlistPromotionAndManualOverrides() throws Exception {
        User mod = user(Role.MODERATOR, null, 0);
        Event e = publishedEvent(mod, 2, 1);
        // five students in a fair draw: 2 seats, 1 waitlist, 2 not this time
        User n1 = user(Role.STUDENT, ProfileStatus.VERIFIED, 0), n2 = user(Role.STUDENT, ProfileStatus.VERIFIED, 0),
             n3 = user(Role.STUDENT, ProfileStatus.VERIFIED, 0);
        User x1 = user(Role.STUDENT, ProfileStatus.VERIFIED, 3), x2 = user(Role.STUDENT, ProfileStatus.VERIFIED, 4);
        User decliner = user(Role.STUDENT, ProfileStatus.VERIFIED, 0);
        List<User> accepting = List.of(n1, n2, n3, x1, x2);
        for (User s : accepting) respond(e, s, "ACCEPTED");
        respond(e, decliner, "DECLINED");

        // students cannot run allocation
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), n1)).andExpect(status().isForbidden());

        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk());
        assertEquals(EventStatus.ALLOCATED, events.findById(e.getId()).orElseThrow().getStatus());

        List<User> newcomers = accepting;
        long selected = newcomers.stream().filter(u -> st(e, u) == ApplicationStatus.SELECTED).count();
        long waitlisted = newcomers.stream().filter(u -> st(e, u) == ApplicationStatus.WAITLISTED).count();
        long notThisTime = newcomers.stream().filter(u -> st(e, u) == ApplicationStatus.NOT_SELECTED).count();
        assertEquals(2, selected); assertEquals(1, waitlisted); assertEquals(2, notThisTime);
        x1 = accepting.stream().filter(u -> st(e, u) == ApplicationStatus.NOT_SELECTED).findFirst().orElseThrow();   // the office adds one who missed out
        assertEquals(ApplicationStatus.WITHDRAWN, st(e, decliner));
        // every accepting student was notified of their result
        for (User s : accepting) assertTrue(notifications.findByUserIdOrderByIdDesc(s.getId()).stream()
                .anyMatch(n -> n.getType().startsWith("ALLOCATION_")), "result notification");

        User wait = newcomers.stream().filter(u -> st(e, u) == ApplicationStatus.WAITLISTED).findFirst().orElseThrow();
        User sel = newcomers.stream().filter(u -> st(e, u) == ApplicationStatus.SELECTED).findFirst().orElseThrow();

        // a SELECTED student declines -> top waitlisted promoted and notified
        respond(e, sel, "DECLINED");
        assertEquals(ApplicationStatus.WITHDRAWN, st(e, sel));
        assertEquals(ApplicationStatus.SELECTED, st(e, wait));
        assertTrue(notified(wait, "PROMOTED"));

        // manual add requires a reason
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/manual-add").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + x1.getEmail() + "\"}"), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/manual-add").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + x1.getEmail() + "\",\"reason\":\"Coordinator request\"}"), mod)).andExpect(status().isOk());
        EventApplication manual = apps.findByEventAndStudent(e, x1).orElseThrow();
        assertEquals(ApplicationStatus.SELECTED, manual.getStatus());   // whatever the draw gave x1, the office's choice wins
        assertEquals(ApplicationSource.MANUAL, manual.getSource());

        // re-running allocation must not overwrite the manual entry
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk());
        manual = apps.findByEventAndStudent(e, x1).orElseThrow();
        assertEquals(ApplicationStatus.SELECTED, manual.getStatus());
        assertEquals(ApplicationSource.MANUAL, manual.getSource());

        // manual remove requires a reason, then frees a spot
        mvc.perform(as(post("/api/office/applications/" + manual.getId() + "/remove").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\" \"}"), mod)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/office/applications/" + manual.getId() + "/remove").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Withdrew by phone\"}"), mod)).andExpect(status().isOk());
        assertEquals(ApplicationStatus.REMOVED, st(e, x1));
        // a removed student stays removed on re-run
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk());
        assertEquals(ApplicationStatus.REMOVED, st(e, x1));

        // audit trail carries reasons
        var log = audit.findByEntityAndEntityIdOrderByIdDesc("event", e.getId());
        assertTrue(log.stream().anyMatch(a -> a.getAction().equals("MANUAL_ADD") && "Coordinator request".equals(a.getReason())));
        assertTrue(log.stream().anyMatch(a -> a.getAction().equals("MANUAL_REMOVE") && "Withdrew by phone".equals(a.getReason())));
        assertTrue(log.stream().anyMatch(a -> a.getAction().equals("WAITLIST_PROMOTED")));
        assertTrue(log.stream().anyMatch(a -> a.getAction().equals("ALLOCATION_RUN")));

        // audit endpoint is moderator-only
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/audit"), n1)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/audit"), mod)).andExpect(status().isOk());
    }

    @Test
    void removingSelectedStudentPromotesWaitlistAndUnverifiedAreIneligible() throws Exception {
        User mod = user(Role.MODERATOR, null, 0);
        Event e = publishedEvent(mod, 1, 1);
        User a = user(Role.STUDENT, ProfileStatus.VERIFIED, 0), b = user(Role.STUDENT, ProfileStatus.VERIFIED, 5);
        respond(e, a, "ACCEPTED"); respond(e, b, "ACCEPTED");
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk());
        if (st(e, a) != ApplicationStatus.SELECTED) { User t = a; a = b; b = t; }   // the draw picks one of the two
        assertEquals(ApplicationStatus.SELECTED, st(e, a));
        assertEquals(ApplicationStatus.WAITLISTED, st(e, b));

        EventApplication appA = apps.findByEventAndStudent(e, a).orElseThrow();
        mvc.perform(as(post("/api/office/applications/" + appA.getId() + "/remove").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"No-show risk\"}"), mod)).andExpect(status().isOk());
        assertEquals(ApplicationStatus.SELECTED, st(e, b));
        assertTrue(notified(b, "PROMOTED"));

        // profile loses verification before allocation -> not eligible
        Event e2 = publishedEvent(mod, 5, 0);
        User c = user(Role.STUDENT, ProfileStatus.VERIFIED, 0);
        respond(e2, c, "ACCEPTED");
        StudentProfile p = profiles.findByUser(c).orElseThrow(); p.setStatus(ProfileStatus.REJECTED); profiles.save(p);
        mvc.perform(as(post("/api/office/events/" + e2.getId() + "/run-allocation"), mod)).andExpect(status().isOk());
        assertEquals(ApplicationStatus.NOT_SELECTED, st(e2, c));
    }
}
