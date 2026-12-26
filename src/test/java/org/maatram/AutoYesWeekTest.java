package org.maatram;

import org.junit.jupiter.api.*;
import org.maatram.model.*;
import org.maatram.repository.AvailabilityRepository;
import org.maatram.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/** "Say yes for me" is on for one week. A day before it turns off the student hears about it, and one tap keeps it on. */
class AutoYesWeekTest extends ShowBase {
    @Autowired AvailabilityRepository plans; @Autowired AutoJoinService auto; @Autowired EventService service;
    private final LocalDate today = Ist.today();
    private User s;
    @BeforeEach void student() { ownZone(); plans.deleteAll(); s = student("Hands free"); Availability a = new Availability(); a.setUser(s); a.setTravelKm(0); a.setRepeat(List.of(java.time.DayOfWeek.values())); plans.save(a); }
    private Availability plan() { return plans.findByUser(s).orElseThrow(); }
    private com.fasterxml.jackson.databind.JsonNode put(String body) throws Exception { Answer r = call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/student/auto"), s, body); assertEquals(200, r.status()); return r.body(); }
    private List<Notification> told(String type) { return notes.findByUserIdOrderByIdDesc(s.getId()).stream().filter(n -> n.getType().equals(type)).toList(); }

    @Test
    void itIsOnForAWeekAndTheReminderComesOnceTheDayBefore() throws Exception {
        var v = put("{\"on\":true}"); assertTrue(v.get("autoJoin").asBoolean()); assertEquals(today.plusDays(7).toString(), v.get("autoUntil").asText()); assertTrue(v.get("autoMore").asBoolean());
        assertEquals(0, auto.weeks(today.plusDays(5), true)); assertTrue(told(AutoJoinService.ENDS).isEmpty());
        assertEquals(0, auto.weeks(today.plusDays(6), false), "nobody is told at night"); assertEquals(1, auto.weeks(today.plusDays(6), true)); assertEquals(0, auto.weeks(today.plusDays(6), true)); assertEquals(0, auto.weeks(today.plusDays(7), true));
        assertEquals(1, told(AutoJoinService.ENDS).size()); assertEquals("\u201cSay yes for me\u201d turns off tomorrow night. Do you want one more week?", told(AutoJoinService.ENDS).get(0).getMessage());
        assertTrue(plan().autoOn(today.plusDays(7)), "still on during the last day"); assertFalse(plan().autoOn(today.plusDays(8)), "and never after it, even when nobody has switched it off yet");
        assertEquals(1, auto.weeks(today.plusDays(8), true)); assertFalse(plan().getAutoJoin()); assertTrue(told(AutoJoinService.OFF).isEmpty(), "the reminder was enough");
        assertFalse(call(get("/api/student/availability"), s, null).body().get("autoJoin").asBoolean());
    }

    @Test
    void oneMoreWeekKeepsItOnButNeverLongerThanTwo() throws Exception {
        put("{\"on\":true}"); auto.weeks(today.plusDays(6), true); assertNull(told(AutoJoinService.ENDS).get(0).getReadAt());
        var v = put("{\"week\":true}"); assertTrue(v.get("autoJoin").asBoolean()); assertEquals(today.plusDays(14).toString(), v.get("autoUntil").asText()); assertFalse(v.get("autoMore").asBoolean());
        assertNotNull(told(AutoJoinService.ENDS).get(0).getReadAt(), "answered, so it does not pop up again");
        assertEquals(today.plusDays(14).toString(), put("{\"week\":true}").get("autoUntil").asText(), "a second tap adds nothing"); assertEquals(today.plusDays(14).toString(), put("{\"on\":true}").get("autoUntil").asText());
        assertEquals(1, auto.weeks(today.plusDays(13), true)); assertEquals(2, told(AutoJoinService.ENDS).size(), "a new week, a new reminder");
        v = put("{\"on\":false}"); assertFalse(v.get("autoJoin").asBoolean()); assertTrue(v.get("autoUntil").isNull());
        assertEquals(today.plusDays(7).toString(), put("{\"week\":true}").get("autoUntil").asText(), "after it is off, one more week starts today");
    }

    @Test
    void withoutAReminderItIsNeverSwitchedOffInSilence() {
        Availability a = plan(); a.setAutoJoin(true); a.setAutoUntil(today.minusDays(1)); plans.save(a);                       // the server was asleep for days
        assertEquals(0, auto.weeks(today, false)); assertTrue(plan().getAutoJoin(), "told in the morning"); assertFalse(plan().autoOn(today), "but it says yes to nothing any more");
        assertEquals(1, auto.weeks(today, true)); assertFalse(plan().getAutoJoin()); assertEquals("\u201cSay yes for me\u201d is off now, because its week is over. Do you want one more week?", told(AutoJoinService.OFF).get(0).getMessage());
        // on since before there were weeks: a full week starts now
        a = plan(); a.setAutoJoin(true); plans.save(a); assertEquals(0, auto.weeks(today, true)); assertEquals(today.plusDays(7), plan().getAutoUntil());
        // only the last day is left: tonight
        a = plan(); a.setAutoUntil(today); plans.save(a); auto.weeks(today, true); assertTrue(told(AutoJoinService.ENDS).get(0).getMessage().contains("turns off tonight."));
    }

    @Test
    void afterItsWeekItSaysYesToNothing() throws Exception {
        put("{\"on\":true}"); Event one = event("During the week", EventStatus.DRAFT, 100, 5); one.setLocationLink("https://maps.app.goo.gl/x"); one = events.save(one); service.publish(office, one.getId());
        assertTrue(apps.findByEventAndStudent(one, s).orElseThrow().isAutoJoined());
        Availability a = plan(); a.setAutoUntil(today.minusDays(1)); plans.save(a);
        Event two = event("After it", EventStatus.DRAFT, 200, 5); two.setLocationLink("https://maps.app.goo.gl/x"); two = events.save(two); service.publish(office, two.getId());
        assertTrue(apps.findByEventAndStudent(two, s).isEmpty()); assertTrue(apps.findByEventAndStudent(one, s).isPresent(), "what was said stays");
    }
}
