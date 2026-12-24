package org.maatram;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.service.Who;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** Proof of what was done: certificates that anybody can check, and totals that keep real people and samples apart. */
class CertificateImpactTest extends ShowBase {
    @org.springframework.beans.factory.annotation.Autowired org.maatram.service.ImpactService impact;
    @BeforeEach void zone() { ownZone(); }
    private Event held(String title, User... came) {
        Event e = event(title, EventStatus.ONGOING, -2, 10); e.setStartAt(Instant.now().minus(3, ChronoUnit.HOURS)); e.setEndAt(e.getStartAt().plus(150, ChronoUnit.MINUTES)); events.save(e);
        for (User u : came) { EventApplication a = yes(e, u); a.setStatus(ApplicationStatus.SELECTED); apps.save(a); attendance.manual(lead, e.getId(), u.getId(), null, AttendanceStatus.PRESENT, null, null); }
        return e;
    }

    @Test
    void theNumberOnThePaperProvesIt() throws Exception {
        lead.setOfficialName("Meena K"); users.save(lead);
        User came = student("Asha R"), absent = student("Bala"); Event e = held("Palm seed plantation", came); EventApplication a = yes(e, absent); a.setStatus(ApplicationStatus.SELECTED); apps.save(a);
        assertEquals(409, call(get("/api/student/events/" + e.getId() + "/certificate"), came, null).status());                    // not finished yet
        attendance.complete(lead, e.getId());
        JsonNode p = call(get("/api/student/events/" + e.getId() + "/certificate"), came, null).body(); String n = p.get("number").asText();
        assertEquals("Asha R", p.get("name").asText()); assertEquals(college, p.get("college").asText()); assertEquals(2.5, p.get("hours").asDouble()); assertEquals("Lake", p.get("venue").asText()); assertEquals("Meena K", p.get("lead").asText()); assertFalse(p.get("sample").asBoolean());
        assertEquals(n, call(get("/api/student/events/" + e.getId() + "/certificate"), came, null).body().get("number").asText());     // always the same number
        assertEquals(403, call(get("/api/student/events/" + e.getId() + "/certificate"), absent, null).status());
        JsonNode real = call(get("/api/catalog/certificate/" + n.substring(0, 5).toLowerCase() + "-" + n.substring(5)), null, null).body();       // open to everybody, however it is typed
        assertTrue(real.get("real").asBoolean()); assertEquals("Asha R", real.get("name").asText()); assertNull(real.get("venue")); assertFalse(real.toString().contains("@"));
        assertFalse(call(get("/api/catalog/certificate/2222222222"), null, null).body().get("real").asBoolean()); assertFalse(call(get("/api/catalog/certificate/x"), null, null).body().get("real").asBoolean());
        JsonNode all = call(get("/api/office/events/" + e.getId() + "/certificates"), lead, null).body(); assertEquals(1, all.size()); assertEquals(n, all.get(0).get("number").asText());
        assertEquals(404, call(get("/api/office/events/" + e.getId() + "/certificates"), official(Role.ZONE_INCHARGE, "Zone x"), null).status());
        attendance.manual(lead, e.getId(), came.getId(), null, AttendanceStatus.ABSENT, "Was not there", null);                     // corrected afterwards: the paper is not real any more
        assertFalse(call(get("/api/catalog/certificate/" + n), null, null).body().get("real").asBoolean());
    }

    @Test
    void aHomeVisitNeverTellsTheAddress() throws Exception {
        User s = student("Chitra"); Event e = held("Visit of the Kumar family", s); e.setPrivateVisit(true); events.save(e); attendance.complete(lead, e.getId());
        String p = call(get("/api/student/events/" + e.getId() + "/certificate"), s, null).body().toString();
        assertFalse(p.contains("Kumar")); assertFalse(p.contains("Lake")); assertTrue(p.contains("Home visit"));
    }

    @Test
    void realPeopleAndSamplesAreCountedApart() throws Exception {
        JsonNode before = call(get("/api/catalog/impact"), null, null).body();
        User a = student("Real 1"), b = student("Real 2"), made = student("Made up"); made.setEmail("x-" + zone.substring(5) + Who.SAMPLE); users.save(made);
        Event e = held("Palm seed plantation", a, b, made); attendance.complete(lead, e.getId());
        assertTrue(call(get("/api/student/events/" + e.getId() + "/certificate"), made, null).body().get("sample").asBoolean());        // a made-up student never gets a real one
        assertEquals(200, call(post("/api/student/events/" + e.getId() + "/report"), a, "{\"text\":\"Planted\",\"count\":40}").status());
        Contribution c = new Contribution(); c.setStudent(b); c.setTitle("Tele"); c.setDate(java.time.LocalDate.now()); c.setCategory(ContributionCategory.TELE_VERIFICATION); c.setCount(12); c.setStatus(ContributionStatus.VERIFIED); contributions.save(c);
        Contribution open = new Contribution(); open.setStudent(b); open.setTitle("Not checked"); open.setDate(java.time.LocalDate.now()); open.setCategory(ContributionCategory.PALM_SEED); open.setCount(999); contributions.save(open);
        assertEquals(before.get("real").get("hours").asLong(), call(get("/api/catalog/impact"), null, null).body().get("real").get("hours").asLong());        // kept for a minute
        var f = org.maatram.service.ImpactService.class.getDeclaredMethod("forget"); f.setAccessible(true); f.invoke(impact);
        JsonNode r = call(get("/api/catalog/impact"), null, null).body().get("real"), r0 = before.get("real"), s = call(get("/api/catalog/impact"), null, null).body().get("sample"), s0 = before.get("sample");
        assertEquals(5, r.get("hours").asLong() - r0.get("hours").asLong()); assertEquals(2, r.get("students").asInt() - r0.get("students").asInt()); assertEquals(1, r.get("colleges").asInt() - r0.get("colleges").asInt());
        assertEquals(40, r.get("seeds").asInt() - r0.get("seeds").asInt()); assertEquals(12, r.get("calls").asInt() - r0.get("calls").asInt()); assertEquals(1, r.get("volunteering").asInt() - r0.get("volunteering").asInt());
        assertEquals(1, s.get("students").asInt() - s0.get("students").asInt()); assertFalse(call(get("/api/catalog/impact"), null, null).body().toString().contains("Real 1"));
    }
}
