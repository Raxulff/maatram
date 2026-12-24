package org.maatram;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** People and volunteering for the tests of the seat reasons, the practice run and the certificates. They share one database. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:show;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
abstract class ShowBase {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JwtService jwt;
    @Autowired UserRepository users; @Autowired StudentProfileRepository profiles; @Autowired CollegeRepository colleges; @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps; @Autowired NotificationRepository notes; @Autowired ContributionRepository contributions; @Autowired AttendanceRepository marks;
    @Autowired AllocationService allocation; @Autowired AttendanceService attendance; @Autowired AttendanceCodes codes; @Autowired AccountService accounts;

    String zone, college; User office, lead;
    void ownZone() {
        String id = UUID.randomUUID().toString().substring(0, 8); zone = "Zone " + id; college = "College " + id;
        colleges.save(new College(college, zone));
        office = official(Role.MODERATOR, null); lead = official(Role.ZONE_INCHARGE, zone);
    }
    User official(Role r, String zone) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); u.setZone(zone); return users.save(u); }
    User student(String name) {
        User u = users.save(new User(UUID.randomUUID() + "@t.local"));
        StudentProfile p = new StudentProfile(); p.setUser(u); p.setName(name); p.setCollege(college); p.setBranch("CSE"); p.setDegree("B.E."); p.setBatchStart(2024); p.setBatchEnd(2028); p.setStatus(ProfileStatus.VERIFIED); profiles.save(p);
        return u;
    }
    /** Accepted "other volunteering" is worth 15 points each. */
    User withPoints(String name, int times) {
        User u = student(name);
        for (int i = 0; i < times; i++) { Contribution c = new Contribution(); c.setStudent(u); c.setTitle("Camp " + i); c.setDate(Ist.today()); c.setStatus(ContributionStatus.VERIFIED); c.setKind(ContributionKind.OUTSIDE); c.setCategory(ContributionCategory.OTHER); contributions.save(c); }
        return u;
    }
    Event event(String title, EventStatus st, long startInHours, int seats) {
        Event e = new Event(); Instant s = Instant.now().plus(startInHours, ChronoUnit.HOURS);
        e.setTitle(title); e.setVenue("Lake"); e.setZone(zone); e.setCapacity(seats); e.setBuffer(1); e.setStatus(st); e.setStartAt(s); e.setEndAt(s.plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(s.minus(1, ChronoUnit.HOURS));
        return events.save(e);
    }
    EventApplication yes(Event e, User s) { EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(s); a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(ApplicationStatus.APPLIED); a.setEagerness(Eagerness.MEDIUM); return apps.save(a); }
    record Answer(int status, JsonNode body) {}
    Answer call(MockHttpServletRequestBuilder b, User u, String body) throws Exception { return callAs(b, u == null ? null : jwt.createToken(u.getId(), u.getEmail()), body); }
    Answer callAs(MockHttpServletRequestBuilder b, String token, String body) throws Exception {
        if (body != null) b.contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) b.header("Authorization", "Bearer " + token);
        var r = mvc.perform(b).andReturn().getResponse(); String t = r.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return new Answer(r.getStatus(), t.isBlank() || !t.startsWith("{") && !t.startsWith("[") ? null : json.readTree(t));
    }
}
