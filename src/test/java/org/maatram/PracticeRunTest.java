package org.maatram;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.stream.StreamSupport;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** The practice run: one official shows everything with sample students, people in the room join, and nothing real is touched. */
class PracticeRunTest extends ShowBase {
    @Autowired PracticeService practice;
    @BeforeEach void zone() { ownZone(); }
    private Answer step(long id, String s, int n) throws Exception { return call(post("/api/office/practice/" + id + "/" + s + "?n=" + n), lead, null); }
    private static List<JsonNode> rows(JsonNode state) { return StreamSupport.stream(state.get("rows").spliterator(), false).toList(); }
    private static long count(JsonNode state, java.util.function.Predicate<JsonNode> p) { return rows(state).stream().filter(p).count(); }

    @Test
    void theWholeWayInAFewMinutes() throws Exception {
        User real = student("Rahul"), stranger = student("Somebody else");
        long usersBefore = users.count(), notesBefore = notes.count();
        // the office plans it, the zone in-charge sends it: before that nobody can see it
        assertEquals(400, call(post("/api/office/practice"), lead, "{\"seats\":0}").status());
        JsonNode s = call(post("/api/office/practice"), lead, "{\"title\":\"Lake day\",\"venue\":\"Lake, cheennai\",\"seats\":8}").body(); long id = s.get("id").asLong(); String code = s.get("join").asText();
        assertEquals("DRAFT", s.get("status").asText()); assertEquals(0, s.get("rows").size()); assertEquals("Practice: Lake day", s.get("title").asText()); assertEquals("Lake, Chennai", s.get("venue").asText()); assertFalse(s.get("newcomer").get("checked").asBoolean());
        s = step(id, "send", 1).body(); assertEquals("PUBLISHED", s.get("status").asText());
        s = step(id, "verify", 1).body(); assertTrue(s.get("newcomer").get("checked").asBoolean());                     // the anchor

        // the presenter's own phone and a guest without an account join with the QR
        assertEquals(410, call(get("/api/auth/practice/abc-defghijklm"), null, null).status());
        assertEquals(id, call(get("/api/auth/practice/" + code), null, null).body().get("id").asLong());
        assertEquals(0, call(get("/api/student/events"), real, null).body().size());                                    // not joined: not there
        assertEquals(200, call(post("/api/student/practice"), real, "{\"code\":\"" + code + "\"}").status());
        assertEquals(id, call(get("/api/student/events"), real, null).body().get(0).get("id").asLong());
        assertEquals(400, call(post("/api/auth/practice"), null, "{\"code\":\"" + code + "\",\"name\":\"  \"}").status());
        JsonNode g = call(post("/api/auth/practice"), null, "{\"code\":\"" + code + "\",\"name\":\"Judge <b>One</b>\"}").body(); String guest = g.get("token").asText();
        assertEquals("Judge bOneb", g.get("user").get("name").asText());                                                // no markup gets in
        assertEquals("STUDENT", callAs(get("/api/me"), guest, null).body().get("role").asText());

        // a guest can answer, but nothing outside the practice run
        Event other = event("A real one", EventStatus.PUBLISHED, 80, 5);
        assertEquals(1, callAs(get("/api/student/events"), guest, null).body().size());
        assertEquals(404, callAs(post("/api/student/events/" + other.getId() + "/respond"), guest, "{\"response\":\"ACCEPTED\"}").status());
        assertEquals(403, callAs(put("/api/student/profile"), guest, "{}").status()); assertEquals(403, callAs(post("/api/me/delete"), guest, "{\"confirm\":\"DELETE\"}").status());
        assertEquals(403, callAs(put("/api/student/availability"), guest, "{}").status()); assertEquals(403, callAs(get("/api/office/students"), guest, null).status());
        assertEquals(404, call(post("/api/student/events/" + id + "/respond"), stranger, "{\"response\":\"ACCEPTED\"}").status());
        assertEquals(200, callAs(post("/api/student/events/" + id + "/respond"), guest, "{\"response\":\"ACCEPTED\"}").status());
        assertEquals(200, call(post("/api/student/events/" + id + "/respond"), real, "{\"response\":\"ACCEPTED\"}").status());

        // sample students say yes until there are none left
        int rounds = 0; do { s = step(id, "yes", 4).body(); } while (s.get("more").asBoolean() && ++rounds < 20);
        assertEquals(PracticeService.PEOPLE + 3, s.get("rows").size()); assertEquals(1, count(s, r -> r.get("name").asText().equals("Nila K")));        // the new one too
        assertEquals(PracticeService.PEOPLE + 3, rows(s).stream().map(r -> r.get("id").asLong()).distinct().count());
        assertEquals(2, count(s, r -> r.get("phone").asBoolean()));

        // the seat rule gives the seats, everybody has a reason
        s = step(id, "seats", 1).body();
        assertEquals("ALLOCATED", s.get("status").asText()); assertEquals(PracticeService.SEATS, count(s, r -> r.get("status").asText().equals("SELECTED"))); assertEquals(4, count(s, r -> r.get("status").asText().equals("WAITLISTED")));
        for (JsonNode r : rows(s)) assertNotNull(r.get("why").get("by"));
        for (int i = 0; i < 40 && s.get("more").asBoolean(); i++) s = step(id, "coming", 1).body();
        assertEquals(1, count(s, r -> r.get("gaveBack").asBoolean())); assertEquals(1, count(s, r -> r.get("why").get("by").asText().equals("MOVED"))); assertEquals(PracticeService.SEATS, count(s, r -> r.get("status").asText().equals("SELECTED")));

        // the days until then are skipped; whoever has no seat can still be added at the venue
        s = step(id, "day", 1).body(); assertEquals("ONGOING", s.get("status").asText());
        String scan = "{\"code\":\"" + codes.venue(id, System.currentTimeMillis() / AttendanceCodes.VENUE_STEP) + "\"}";
        String result = callAs(post("/api/student/check-in"), guest, scan).body().get("result").asText();
        assertTrue(Set.of("PRESENT", "ASKED").contains(result), result);
        if (result.equals("ASKED")) assertEquals(200, call(post("/api/staff/events/" + id + "/attendance/manual"), lead, "{\"studentId\":" + g.get("user").get("id").asLong() + ",\"status\":\"PRESENT\"}").status());
        assertFalse(call(get("/api/student/today"), real, null).body().get("items").isEmpty() && count(s, r -> r.get("phone").asBoolean() && r.get("status").asText().equals("SELECTED")) == 2);
        for (int i = 0; i < 40 && s.get("more").asBoolean(); i++) s = step(id, "arrive", 2).body();
        JsonNode live = call(get("/api/staff/events/" + id + "/attendance/live"), lead, null).body();
        assertTrue(live.get("present").asInt() >= PracticeService.SEATS - 3);
        s = step(id, "finish", 1).body(); assertEquals("COMPLETED", s.get("status").asText()); assertTrue(count(s, r -> "ABSENT".equals(r.path("mark").asText())) >= 1);

        // a certificate, clearly marked as practice
        JsonNode paper = callAs(get("/api/student/events/" + id + "/certificate"), guest, null).body();
        assertTrue(paper.get("sample").asBoolean()); assertEquals("Judge bOneb", paper.get("name").asText());
        assertTrue(call(get("/api/catalog/certificate/" + paper.get("number").asText()), null, null).body().get("sample").asBoolean());

        // the count: 1 for everybody who came, 0 for the others; whoever had a seat and did not come is remembered
        for (JsonNode r : rows(s)) if (r.has("count")) { String mark = r.path("mark").asText(); assertEquals("PRESENT".equals(mark) ? 1 : 0, r.get("count").asInt(), r.toString()); assertEquals("ABSENT".equals(mark), r.get("missed").asBoolean()); assertEquals(0, r.get("before").asInt()); }
        assertEquals(count(s, r -> "PRESENT".equals(r.path("mark").asText())), s.get("had").asInt()); assertEquals(20, s.get("worth").asInt(), "a lake day is other work: 5 for coming and 15");
        // the next ones: everybody says yes again, and after a few everybody has been there
        Set<Long> last = new HashSet<>(); for (JsonNode r : rows(s)) if (r.get("status").asText().equals("SELECTED")) last.add(r.get("id").asLong());
        for (int round = 2; round <= 3; round++) {
            s = step(s.get("id").asLong(), "again", 1).body(); assertEquals(round, s.get("round").asInt()); assertEquals("ALLOCATED", s.get("status").asText()); assertEquals(code, s.get("join").asText());
            Set<Long> now = new HashSet<>(); for (JsonNode r : rows(s)) if (r.get("status").asText().equals("SELECTED")) now.add(r.get("id").asLong());
            assertEquals(PracticeService.SEATS, now.size()); if (round == 2) for (JsonNode r : rows(s)) if (now.contains(r.get("id").asLong())) assertEquals(0, r.get("before").asInt(), "only those who have not been there");
            assertTrue(Collections.disjoint(last, now) || round == 2, "nobody goes twice in a row"); last = now;
        }
        assertEquals(PracticeService.PEOPLE + 3, s.get("had").asInt(), "21 people, 8 seats: after the third one everybody had a turn");
        assertEquals(3, callAs(get("/api/student/events"), guest, null).body().size());                                 // on the phones too
        assertEquals(s.get("id").asLong(), call(get("/api/office/practice"), lead, null).body().get("id").asLong());

        // nothing of it counts anywhere
        assertEquals(1, call(get("/api/office/events"), lead, null).body().size());                                     // only the real one
        assertTrue(contributions.findByStudent(real).isEmpty());
        Event next = event("Next", EventStatus.APPLICATIONS_CLOSED, 100, 1); yes(next, real); yes(next, stranger); allocation.run(office, next.getId());
        assertEquals("NAME", SeatReason.read(apps.findByEventAndStudent(next, real).orElseThrow()).get("by"));          // still level with somebody who never took part
        assertEquals(0, call(get("/api/student/turn"), real, null).body().get("went").asInt()); assertEquals(0, call(get("/api/student/turn"), real, null).body().get("points").asInt());
        assertTrue(notes.findByUserIdOrderByIdDesc(lead.getId()).stream().noneMatch(n -> n.getEventId() != null && n.getEventId() == id));
        assertEquals(0, call(get("/api/office/home"), lead, null).body().get("upcomingEvents").findValuesAsText("title").stream().filter(t -> t.startsWith("Practice")).count());

        // deleted: no trace, and the guest's sign-in is over
        User intruder = official(Role.ZONE_INCHARGE, "Zone other"); assertEquals(404, call(delete("/api/office/practice/" + id), intruder, null).status());
        assertEquals(200, call(delete("/api/office/practice/" + id), lead, null).status());
        assertEquals(401, callAs(get("/api/me"), guest, null).status()); assertEquals(410, call(get("/api/auth/practice/" + code), null, null).status());
        assertFalse(call(get("/api/catalog/certificate/" + paper.get("number").asText()), null, null).body().get("real").asBoolean());
        assertTrue(events.findById(id).isEmpty()); assertTrue(events.practices().stream().noneMatch(x -> lead.getId().equals(x.getCreatedBy())), "the next ones are gone too"); assertTrue(notes.findByEventId(id).isEmpty()); assertEquals(usersBefore + 1, users.count());        // the intruder of this test
        assertTrue(notes.count() - notesBefore <= 6);                                                                    // only what the real volunteering above told
    }

    @Test
    void aThousandStudentsForTheBigScreen() throws Exception {
        JsonNode x = call(get("/api/office/practice/thousand"), lead, null).body();
        assertEquals(1000, x.get("students").asInt()); assertEquals(50, x.get("seats").asInt()); assertEquals(20, x.get("turns").size()); assertEquals(1, x.get("most").asInt()); assertEquals(20, x.get("points").size());
        assertEquals(403, call(get("/api/office/practice/thousand"), student("No"), null).status());
    }

    @Test
    void aForgottenOneIsDeletedByItself() {
        Event e = practice.start(lead, null); assertEquals(0, practice.clearOld()); assertEquals(PracticeService.SEATS, e.getCapacity());
        e.setPracticeFrom(Instant.now().minus(PracticeService.LASTS).minus(Duration.ofMinutes(1))); events.save(e);
        assertTrue(practice.current(lead).isEmpty()); assertEquals(1, practice.clearOld()); assertTrue(events.findById(e.getId()).isEmpty());
        Event first = practice.start(lead, null), second = practice.start(lead, null);                                                // starting again replaces the old one
        assertTrue(events.findById(first.getId()).isEmpty()); practice.clear(second);
    }

    @Test
    void theSampleStudentsComeFromManyCollegesAndStartWithNothing() {
        List<User> all = new ArrayList<>(); for (int c = 1; c < 6; c++) colleges.save(new College(c + " " + college, zone));
        for (int i = 0; i < 24; i++) {
            User u = i % 6 == 0 ? withPoints("P" + i, 1) : student("S" + i); u.setEmail("h" + i + "-" + zone.substring(5) + Who.SAMPLE); all.add(users.save(u));
            StudentProfile p = profiles.findByUser(u).orElseThrow(); if (i % 6 > 0) p.setCollege(i % 6 + " " + college); p.setBatchStart(2023 + i / 6); profiles.save(p);
        }
        Event old = event("Old", EventStatus.APPLICATIONS_CLOSED, 50, 9); for (int i = 0; i < 24; i++) yes(old, all.get(i));
        allocation.run(office, old.getId()); old.setStatus(EventStatus.COMPLETED); events.save(old);
        Event e = practice.start(lead, null); practice.step(lead, e.getId(), "send", 1); for (int i = 0; i < 10; i++) practice.step(lead, e.getId(), "yes", 6);
        practice.step(lead, e.getId(), "seats", 1);
        Set<Object> reasons = new HashSet<>(); Set<String> from = new HashSet<>();
        for (EventApplication a : apps.findByEvent(e)) { var why = SeatReason.read(a); reasons.add(why.get("by")); assertEquals(0, why.get("count"), "what they did for real does not count here"); if (a.getStatus() == ApplicationStatus.SELECTED) from.add(profiles.findByUser(a.getStudent()).orElseThrow().getCollege()); }
        assertTrue(reasons.contains("COLLEGE") || reasons.contains("YEAR"), reasons.toString()); assertEquals(6, from.size(), "8 seats, and every one of the 6 colleges has one");
        assertEquals(PracticeService.PEOPLE, apps.findByEvent(e).size()); practice.clear(e);
        assertEquals(24, users.findAll().stream().filter(u -> u.getEmail().endsWith(zone.substring(5) + Who.SAMPLE)).count());        // the sample students themselves stay
    }
}
