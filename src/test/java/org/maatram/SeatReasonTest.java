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
    /** Two said yes for one seat: the first got it (0 credits, and the others go first now), the second waited (10 credits). */
    private User[] before() {
        User had = student("Had one"), waited = student("Waited"); Event old = event("Before", EventStatus.APPLICATIONS_CLOSED, 48, 1); yes(old, had); yes(old, waited);
        allocation.run(office, old.getId());
        boolean first = apps.findByEventAndStudent(old, had).orElseThrow().getStatus() == ApplicationStatus.SELECTED;
        old.setStatus(EventStatus.COMPLETED); events.save(old);
        return first ? new User[]{had, waited} : new User[]{waited, had};
    }

    @Test
    void everyStepOfTheRuleIsNamedForWhatItIs() throws Exception {
        User[] b = before(); User fresh1 = student("New 1"), fresh2 = student("New 2"), helper = withPoints("Helper", 2);
        Event e = event("Lake", EventStatus.APPLICATIONS_CLOSED, 100, 3); for (User s : new User[]{b[0], b[1], fresh1, fresh2, helper}) yes(e, s);
        allocation.run(office, e.getId());
        // the order: waited (10 credits), helper (0 credits, 30 points), New 1 by the alphabet | New 2, had one (lets the others go first)
        var waited = why(e, b[1]);
        assertEquals("CREDITS", waited.get("by")); assertEquals(10, waited.get("credits")); assertEquals(1, waited.get("place")); assertEquals(5, waited.get("yes")); assertEquals(3, waited.get("places"));
        assertEquals(1, waited.get("asked")); assertEquals(0, waited.get("seats")); assertEquals(0, waited.get("edge"));
        assertEquals("POINTS", why(e, helper).get("by")); assertEquals(30, why(e, helper).get("points"));
        assertEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(e, fresh1).orElseThrow().getStatus());
        assertEquals("NAME", why(e, fresh1).get("by")); assertEquals("NAME", why(e, fresh2).get("by"));                 // both hear the same truth
        var had = why(e, b[0]);
        assertEquals("REST", had.get("by")); assertEquals(0, had.get("credits")); assertEquals(5, had.get("place")); assertEquals(1, had.get("seats")); assertEquals(10, had.get("gain"));
        assertTrue(notes.findByUserIdOrderByIdDesc(b[0].getId()).get(0).getMessage().startsWith("You had a seat not long ago, so Lake went to others. You get 10 credits"));
        // the student sees it on the page, others do not
        var list = call(get("/api/student/events"), b[1], null).body();
        for (var row : list) if (row.get("id").asLong() == e.getId()) assertEquals("CREDITS", row.get("why").get("by").asText());
        assertEquals(2, list.size());
        assertFalse(call(get("/api/student/events/" + e.getId() + "/board"), b[1], null).body().toString().contains("\"why\""));
        // later points or credits never rewrite it
        withPoints("Somebody else", 3); assertEquals(10, why(e, b[1]).get("credits"));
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
        // before the seats are given the student sees what a yes is worth and whether the others go first
        var row = call(get("/api/student/events"), d, null).body().get(0); assertEquals(0, row.get("credits").asInt()); assertEquals(10, row.get("gain").asInt()); assertTrue(row.get("rest").isNull());
        allocation.run(office, e.getId());
        assertEquals(java.util.Set.of(a.getId(), c.getId()), apps.findByEvent(e).stream().filter(x -> x.getStatus() == ApplicationStatus.SELECTED).map(x -> x.getStudent().getId()).collect(java.util.stream.Collectors.toSet()));
        assertEquals("COLLEGE", why(e, c).get("by")); assertEquals("COLLEGE", why(e, b).get("by")); assertEquals("COLLEGE", why(e, d).get("by"));
        Event three = event("Three", EventStatus.APPLICATIONS_CLOSED, 90, 1); yes(three, b); yes(three, d); allocation.run(office, three.getId());        // 90 h is before 100 h: nobody was there last time
        assertEquals(ApplicationStatus.SELECTED, apps.findByEventAndStudent(three, b).orElseThrow().getStatus()); assertEquals("NAME", why(three, d).get("by"));
        // the next one in the calendar: whoever has a seat at Turns stands behind, and hears where they had it
        Event next = event("Next", EventStatus.PUBLISHED, 150, 1);
        row = null; for (var x : call(get("/api/student/events"), a, null).body()) if (x.get("id").asLong() == next.getId()) row = x;
        assertEquals("Turns", row.get("rest").asText()); assertFalse(row.get("restMissed").asBoolean());
        assertEquals("Turns", call(get("/api/student/credits"), a, null).body().get("rest").asText()); assertEquals("Next", call(get("/api/student/credits"), a, null).body().get("restAt").asText());
        assertEquals(200, call(post("/api/student/events/" + next.getId() + "/respond"), a, "{\"response\":\"ACCEPTED\"}").status());
        allocation.run(office, next.getId()); assertEquals("ROOM", why(next, a).get("by"));                              // nobody else wanted it
        // the office sees the same account
        var sheet = call(get("/api/office/students/" + profiles.findByUser(d).orElseThrow().getId()), lead, null).body(); assertEquals(20, sheet.get("account").get("credits").asInt()); assertEquals(2, sheet.get("account").get("lines").size());
        for (var x : call(get("/api/office/students"), lead, null).body()) if (x.get("name").asText().equals("D")) assertEquals(20, x.get("credits").asInt());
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
