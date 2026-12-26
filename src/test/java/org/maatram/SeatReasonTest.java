package org.maatram;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.service.SeatReason;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** "Why did I get this seat?" must name what really decided, with the numbers of that moment. */
class SeatReasonTest extends ShowBase {
    @BeforeEach void zone() { ownZone(); }
    private Map<String, Object> why(Event e, User s) { return SeatReason.read(apps.findByEventAndStudent(e, s).orElseThrow()); }
    /** Two said yes for one seat: the first got it and came (count 1), the second has not been there yet (count 0). */
    private User[] before() {
        User had = student("Had one"), waited = student("Waited"); Event old = event("Before", EventStatus.APPLICATIONS_CLOSED, 48, 1); yes(old, had); yes(old, waited);
        allocation.run(office, old.getId());
        assertEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(old, had).orElseThrow().getStatus()); came(old, had, AttendanceStatus.PRESENT);
        return new User[]{had, waited};
    }
    private void came(Event e, User s, AttendanceStatus how) {
        Attendance a = new Attendance(); a.setEvent(e); a.setStudent(s); a.setStatus(how); a.setMethod(AttendanceMethod.MANUAL); marks.save(a);
        e = events.findById(e.getId()).orElseThrow(); e.setStatus(EventStatus.COMPLETED); events.save(e);
    }

    @Test
    void everyStepOfTheRuleIsNamedForWhatItIs() throws Exception {
        User[] b = before(); User fresh1 = student("New 1"), fresh2 = student("New 2"), helper = withPoints("Helper", 2);
        Event e = event("Lake", EventStatus.APPLICATIONS_CLOSED, 100, 3); for (User s : new User[]{b[0], b[1], fresh1, fresh2, helper}) yes(e, s);
        allocation.run(office, e.getId());
        // the order: helper (30 points), New 1 and New 2 by the alphabet | Waited, had one (was there already)
        assertEquals("POINTS", why(e, helper).get("by")); assertEquals(30, why(e, helper).get("points")); assertEquals(1, why(e, helper).get("place")); assertEquals(5, why(e, helper).get("yes")); assertEquals(3, why(e, helper).get("places"));
        assertEquals("NAME", why(e, fresh2).get("by")); assertEquals("NAME", why(e, b[1]).get("by"));                 // both hear the same truth
        var had = why(e, b[0]);
        assertEquals("COUNT", had.get("by")); assertEquals(1, had.get("count")); assertEquals(0, had.get("edge")); assertEquals(5, had.get("place"));
        assertEquals("No seat at Lake this time. It went to students who were there fewer times than you, so everybody gets a turn.", notes.findByUserIdOrderByIdDesc(b[0].getId()).get(0).getMessage());
        // the student sees it on the page, others do not
        var list = call(get("/api/student/events"), b[0], null).body();
        for (var row : list) if (row.get("id").asLong() == e.getId()) assertEquals("COUNT", row.get("why").get("by").asText());
        assertEquals(2, list.size());
        assertFalse(call(get("/api/student/events/" + e.getId() + "/board"), b[1], null).body().toString().contains("\"why\""));
        // what comes later never rewrites it
        came(e, helper, AttendanceStatus.PRESENT); assertEquals(0, why(e, helper).get("count")); assertEquals(1, why(e, b[0]).get("count"));
    }

    @Test
    void whoeverHasNotBeenThereGoesFirstAndAMissedSeatIsSaid() throws Exception {
        User[] b = before(); Event e = event("Second", EventStatus.APPLICATIONS_CLOSED, 100, 1); yes(e, b[0]); yes(e, b[1]); allocation.run(office, e.getId());
        assertEquals("COUNT", why(e, b[1]).get("by")); assertEquals(0, why(e, b[1]).get("count")); assertEquals(1, why(e, b[1]).get("edge")); assertEquals(1, why(e, b[1]).get("place"));
        came(e, b[1], AttendanceStatus.ABSENT);
        Event open = event("Open", EventStatus.PUBLISHED, 200, 1); for (var x : call(get("/api/student/events"), b[1], null).body()) if (x.get("id").asLong() == open.getId()) { assertTrue(x.get("missed").asBoolean(), "so the page does not say: you are among the first"); assertEquals(0, x.get("count").asInt()); }
        User fresh = student("Zoe"); Event f = event("Third", EventStatus.PUBLISHED, 150, 1); yes(f, b[1]); yes(f, fresh); allocation.run(office, f.getId());
        assertEquals("MISSED", why(f, b[1]).get("by")); assertEquals("MISSED", why(f, fresh).get("by")); assertEquals(1, why(f, b[1]).get("missed"));
        assertTrue(call(get("/api/office/events/" + f.getId() + "/applications"), lead, null).body().toString().contains("\"missedAt\":\"Second\""));
        // the seats are given again when everybody with one is coming: nobody hears that there was a seat for everybody
        allocation.confirm(fresh, f.getId()); allocation.run(office, f.getId()); assertEquals("MISSED", why(f, b[1]).get("by"));
        User late = student("Late"); yes(f, late); allocation.run(office, f.getId()); assertEquals("FULL", why(f, late).get("by"));
    }

    @Test
    void seatsForEverybodyMovedUpFreeSeatAndByHand() throws Exception {
        User a = student("A"), b = student("B"), c = student("C"), d = student("D");
        Event room = event("Room for all", EventStatus.APPLICATIONS_CLOSED, 100, 4); yes(room, a); yes(room, b); allocation.run(office, room.getId());
        assertEquals("ROOM", why(room, a).get("by"));
        assertEquals(200, call(post("/api/student/events/" + room.getId() + "/respond"), c, "{\"response\":\"ACCEPTED\"}").status());
        assertEquals("FIRST", why(room, c).get("by"));
        allocation.manualAdd(lead, room.getId(), d.getId(), null, "Knows the place");
        assertEquals("ADDED", why(room, d).get("by"));
        User x = student("X"), y = student("Y"); Event one = event("One seat", EventStatus.APPLICATIONS_CLOSED, 100, 1); yes(one, x); yes(one, y); allocation.run(office, one.getId());
        User in = apps.findByEventAndStudent(one, x).orElseThrow().getStatus() == ApplicationStatus.SELECTED ? x : y, waiting = in == x ? y : x;
        assertEquals("NAME", why(one, waiting).get("by"));
        assertEquals(200, call(post("/api/student/events/" + one.getId() + "/respond"), in, "{\"response\":\"DECLINED\"}").status());
        assertEquals("MOVED", why(one, waiting).get("by")); assertEquals(2, why(one, waiting).get("place"));
    }

    @Test
    void collegesAndYearsTakeTurnsAndTheStudentIsTold() throws Exception {
        String near = "Near " + college; colleges.save(new College(near, zone));
        User a = withPoints("A", 2), b = student("B"), c = student("C"), d = student("D");
        StudentProfile p = profiles.findByUser(b).orElseThrow(); p.setBatchStart(2025); profiles.save(p); p = profiles.findByUser(c).orElseThrow(); p.setCollege(near); profiles.save(p);
        Event e = event("Turns", EventStatus.PUBLISHED, 100, 2); for (User s : new User[]{a, b, c, d}) yes(e, s);
        // before the seats are given the student sees where they stand and what coming brings
        var row = call(get("/api/student/events"), d, null).body().get(0); assertEquals(0, row.get("count").asInt()); assertEquals(20, row.get("worth").asInt()); assertTrue(row.get("next").isNull()); assertTrue(row.get("rest").isNull());
        allocation.run(office, e.getId());
        assertEquals(java.util.Set.of(a.getId(), c.getId()), apps.findByEvent(e).stream().filter(x -> x.getStatus() == ApplicationStatus.SELECTED).map(x -> x.getStudent().getId()).collect(java.util.stream.Collectors.toSet()));
        assertEquals("COLLEGE", why(e, c).get("by")); assertEquals("COLLEGE", why(e, b).get("by")); assertEquals("COLLEGE", why(e, d).get("by"));
        Event three = event("Three", EventStatus.APPLICATIONS_CLOSED, 90, 1); yes(three, b); yes(three, d); allocation.run(office, three.getId());        // 90 h is before 100 h: nobody was there last time
        assertEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(three, b).orElseThrow().getStatus()); assertEquals("NAME", why(three, d).get("by"));
        // whoever has a seat already hears that it counts
        Event next = event("Next", EventStatus.PUBLISHED, 150, 1);
        row = null; for (var x : call(get("/api/student/events"), a, null).body()) if (x.get("id").asLong() == next.getId()) row = x;
        assertEquals("Turns", row.get("next").asText()); assertEquals(1, row.get("count").asInt()); assertTrue(row.get("rest").isNull(), "only home visits and More points first put the others in front of everything");
        var mine = call(get("/api/student/turn"), a, null).body(); assertEquals("Turns", mine.get("next").asText()); assertEquals(1, mine.get("count").asInt()); assertEquals(0, mine.get("went").asInt());
        assertEquals(200, call(post("/api/student/events/" + next.getId() + "/respond"), a, "{\"response\":\"ACCEPTED\"}").status());
        allocation.run(office, next.getId()); assertEquals("ROOM", why(next, a).get("by"));                              // nobody else wanted it
        // the office sees the same count
        var sheet = call(get("/api/office/students/" + profiles.findByUser(a).orElseThrow().getId()), lead, null).body(); assertEquals(2, sheet.get("account").get("count").asInt()); assertEquals(2, sheet.get("account").get("lines").size());
        for (var x : call(get("/api/office/students"), lead, null).body()) if (x.get("name").asText().equals("A")) assertEquals(2, x.get("count").asInt());
    }

    @Test
    void withMorePointsFirstTheReasonIsExperience() {
        User old = withPoints("Old hand", 3), mid = withPoints("Some", 1), keen = withPoints("Keen", 1), fresh = student("New");
        Event e = event("Expert", EventStatus.APPLICATIONS_CLOSED, 100, 2); e.setPriority("MORE_POINTS"); events.save(e);
        for (User s : new User[]{fresh, mid, old}) yes(e, s); EventApplication k = yes(e, keen); k.setEagerness(Eagerness.HIGH); apps.save(k);
        allocation.run(office, e.getId());
        assertEquals("EXPERIENCE", why(e, old).get("by")); assertEquals(45, why(e, old).get("points")); assertEquals("WISH", why(e, keen).get("by")); assertEquals("WISH", why(e, mid).get("by"));
        assertEquals("EXPERIENCE", why(e, fresh).get("by")); assertEquals(15, why(e, fresh).get("edge")); assertEquals(0, why(e, fresh).get("points"));
    }
}
