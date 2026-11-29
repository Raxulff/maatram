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
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Re-running the allocation again and again must stay consistent. */
@SpringBootTest
@AutoConfigureMockMvc
class ReallocationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired ContributionRepository contributions;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired NotificationRepository notifications;
    @Autowired AuditLogRepository audit;
    @Autowired JwtService jwt;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User student(int verifiedContributions) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName("N"); p.setCollege("C"); p.setBranch("B"); p.setDegree("D"); p.setStatus(ProfileStatus.VERIFIED);
        profiles.save(p);
        for (int i = 0; i < verifiedContributions; i++) {
            Contribution c = new Contribution();
            c.setStudent(u); c.setTitle("t" + i); c.setDate(LocalDate.now()); c.setHours(2); c.setStatus(ContributionStatus.VERIFIED);
            contributions.save(c);
        }
        return u;
    }
    private void respond(Event e, User s, String r) throws Exception {
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/respond").contentType(MediaType.APPLICATION_JSON)
                .content("{\"response\":\"" + r + "\"}"), s)).andExpect(status().isOk());
    }
    private void allocate(Event e, User mod) throws Exception {
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk());
    }
    private Map<ApplicationStatus, Set<Long>> snapshot(Event e) {
        return apps.findByEvent(e).stream().collect(Collectors.groupingBy(EventApplication::getStatus,
                () -> new EnumMap<>(ApplicationStatus.class), Collectors.mapping(a -> a.getStudent().getId(), Collectors.toSet())));
    }
    private int count(Map<ApplicationStatus, Set<Long>> m, ApplicationStatus s) { return m.getOrDefault(s, Set.of()).size(); }

    @Test
    void rerunningKeepsTheSameResultAndRespectsDeclinesManualEntriesAndRemovals() throws Exception {
        User mod = new User(UUID.randomUUID() + "@t.local"); mod.setRole(Role.MODERATOR); mod = users.save(mod);
        Event e = new Event();
        e.setTitle("E"); e.setVenue("V"); e.setCapacity(2); e.setBuffer(1);
        e.setStartAt(Instant.now().plus(10, ChronoUnit.DAYS)); e.setEndAt(Instant.now().plus(11, ChronoUnit.DAYS));
        e.setApplyDeadline(Instant.now().plus(5, ChronoUnit.DAYS)); e.setStatus(EventStatus.PUBLISHED); e.setCreatedBy(mod.getId());
        e = events.save(e);

        // five verified students with identical standing: the tie-break decides, and must not change between runs
        List<User> s = new ArrayList<>();
        for (int i = 0; i < 5; i++) { s.add(student(1)); respond(e, s.get(i), "ACCEPTED"); }
        for (EventApplication a : apps.findByEvent(e)) { a.setAppliedAt(Instant.parse("2026-01-01T00:00:00Z")); apps.save(a); }   // exact ties

        allocate(e, mod);
        var first = snapshot(e);
        assertEquals(2, count(first, ApplicationStatus.SELECTED));
        assertEquals(1, count(first, ApplicationStatus.WAITLISTED));
        assertEquals(2, count(first, ApplicationStatus.NOT_SELECTED));

        // run it again and again: the very same people, and no repeat notifications
        long notesBefore = notifications.count();
        allocate(e, mod); allocate(e, mod);
        assertEquals(first, snapshot(e), "re-running with the same applicants must not reshuffle anyone");
        assertEquals(notesBefore, notifications.count(), "students are only notified when their result changes");
        // the response says nothing changed, and no extra history entry is written for it
        long runsBefore = audit.findByEntityAndEntityIdOrderByIdDesc("event", e.getId()).stream().filter(x -> x.getAction().equals("ALLOCATION_RUN")).count();
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.changed").value(0)).andExpect(jsonPath("$.firstRun").value(false));
        assertEquals(runsBefore, audit.findByEntityAndEntityIdOrderByIdDesc("event", e.getId()).stream().filter(x -> x.getAction().equals("ALLOCATION_RUN")).count());

        // a selected student gives up their place: the waitlisted one is promoted, then a re-run stays consistent
        Long selectedId = first.get(ApplicationStatus.SELECTED).iterator().next();
        User giver = s.stream().filter(u -> u.getId().equals(selectedId)).findFirst().orElseThrow();
        respond(e, giver, "DECLINED");
        var afterDecline = snapshot(e);
        assertEquals(2, count(afterDecline, ApplicationStatus.SELECTED), "the waitlisted student takes the free seat");
        allocate(e, mod);
        var rerun = snapshot(e);
        assertEquals(2, count(rerun, ApplicationStatus.SELECTED));
        assertFalse(rerun.getOrDefault(ApplicationStatus.SELECTED, Set.of()).contains(selectedId), "someone who declined is never selected again");
        assertTrue(rerun.getOrDefault(ApplicationStatus.WAITLISTED, Set.of()).size() <= 1, "the waitlist never exceeds the buffer");

        // the moderator adds a student manually: they take a seat, the rest of the run shrinks to fit, and they survive re-runs
        Long manualId = rerun.get(ApplicationStatus.NOT_SELECTED).iterator().next();
        User manual = s.stream().filter(u -> u.getId().equals(manualId)).findFirst().orElseThrow();
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/manual-add").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + manual.getEmail() + "\",\"reason\":\"Coordinator request\"}"), mod)).andExpect(status().isOk());
        allocate(e, mod);
        var withManual = snapshot(e);
        assertTrue(withManual.get(ApplicationStatus.SELECTED).contains(manualId), "manual entries survive a re-run");
        assertEquals(2, count(withManual, ApplicationStatus.SELECTED), "capacity is never exceeded, manual entries included");

        // a removed student stays removed through further re-runs
        Long removeId = withManual.get(ApplicationStatus.SELECTED).stream().filter(id -> !id.equals(manualId)).findFirst().orElseThrow();
        Long appId = apps.findByEvent(e).stream().filter(a -> a.getStudent().getId().equals(removeId)).findFirst().orElseThrow().getId();
        mvc.perform(as(post("/api/office/applications/" + appId + "/remove").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Not available\"}"), mod)).andExpect(status().isOk());
        allocate(e, mod);
        var end = snapshot(e);
        assertTrue(end.getOrDefault(ApplicationStatus.REMOVED, Set.of()).contains(removeId));
        assertFalse(end.getOrDefault(ApplicationStatus.SELECTED, Set.of()).contains(removeId));
        assertTrue(count(end, ApplicationStatus.SELECTED) <= 2);
    }
}
