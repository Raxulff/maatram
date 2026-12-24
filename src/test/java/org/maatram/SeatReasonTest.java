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
    /** Two said yes for one seat: the first got it (0.5 - 1 = -50 credits now), the second waited (+50). */
    private User[] before() {
        User had = student("Had one"), waited = student("Waited"); Event old = event("Before", EventStatus.APPLICATIONS_CLOSED, 48, 1); yes(old, had); yes(old, waited);
        allocation.run(office, old.getId());
        boolean first = apps.findByEventAndStudent(old, had).orElseThrow().getStatus() == ApplicationStatus.SELECTED;
        old.setStatus(EventStatus.COMPLETED); events.save(old);
        return first ? new User[]{had, waited} : new User[]{waited, had};
    }

    @Test
    void creditsPointsAndTheDrawAreNamedForWhatTheyAre() throws Exception {
        User[] b = before(); User fresh1 = student("New 1"), fresh2 = student("New 2"), helper = withPoints("Helper", 2);
        Event e = event("Lake", EventStatus.APPLICATIONS_CLOSED, 100, 3); for (User s : new User[]{b[0], b[1], fresh1, fresh2, helper}) yes(e, s);
        allocation.run(office, e.getId());
        // the order: waited (+50), helper (0 credits, 30 points), one of the new ones by the draw | the other new one, had one (-50)
        var waited = why(e, b[1]);
        assertEquals("CREDITS", waited.get("by")); assertEquals(50, waited.get("credits")); assertEquals(1, waited.get("place")); assertEquals(5, waited.get("yes")); assertEquals(3, waited.get("places"));
        assertEquals(1, waited.get("asked")); assertEquals(0, waited.get("seats")); assertEquals(0, waited.get("edge"));
        assertEquals("POINTS", why(e, helper).get("by")); assertEquals(30, why(e, helper).get("points"));
        boolean one = apps.findByEventAndStudent(e, fresh1).orElseThrow().getStatus() == ApplicationStatus.SELECTED;
        assertEquals("DRAW", why(e, one ? fresh1 : fresh2).get("by")); assertEquals("DRAW", why(e, one ? fresh2 : fresh1).get("by"));      // both hear the same truth
        var had = why(e, b[0]);
        assertEquals("CREDITS", had.get("by")); assertEquals(-50, had.get("credits")); assertEquals(0, had.get("edge")); assertEquals(1, had.get("seats"));
        // the student sees it on the page, others do not
        var list = call(get("/api/student/events"), b[1], null).body();
        for (var row : list) if (row.get("id").asLong() == e.getId()) assertEquals("CREDITS", row.get("why").get("by").asText());
        assertEquals(2, list.size());
        assertFalse(call(get("/api/student/events/" + e.getId() + "/board"), b[1], null).body().toString().contains("\"why\""));
        // later points or credits never rewrite it
        withPoints("Somebody else", 3); assertEquals(50, why(e, b[1]).get("credits"));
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
        assertEquals("DRAW", why(one, waiting).get("by"));
        assertEquals(200, call(post("/api/student/events/" + one.getId() + "/respond"), in, "{\"response\":\"DECLINED\"}").status());
        assertEquals("MOVED", why(one, waiting).get("by")); assertEquals(2, why(one, waiting).get("place"));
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
