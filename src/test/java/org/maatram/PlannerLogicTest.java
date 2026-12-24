package org.maatram;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** What the availability planner decides: free days with exceptions, one place at a time, and no seat left empty. It counts students, so it has a database of its own. */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:planner;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class PlannerLogicTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired CollegeRepository colleges;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AvailabilityRepository plans;
    @Autowired NotificationRepository notes;
    @Autowired ContributionRepository contributions;
    @Autowired AllocationService allocation;
    @Autowired SeatFiller filler;
    @Autowired EventAutomation automation;
    @Autowired JwtService jwt;

    private String zone, college;
    private User office;
    /** Every test has its own zone, so only its own students are counted and asked. */
    @BeforeEach
    void ownZone() {
        String id = UUID.randomUUID().toString().substring(0, 8);
        zone = "Zone " + id; college = "College " + id;
        colleges.save(new College(college, zone));
        office = new User(UUID.randomUUID() + "@t.local"); office.setRole(Role.MODERATOR); office = users.save(office);
    }
    private static LocalDate day(int ahead) { return Ist.today().plusDays(ahead); }
    private static Instant at(LocalDate d, int hour) { return d.atTime(hour, 0).atZone(Ist.ZONE).toInstant(); }
    private User student(String name, LocalDate... free) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName(name); p.setCollege(college); p.setBranch("B"); p.setDegree("D"); p.setYear(2); p.setStatus(ProfileStatus.VERIFIED);
        profiles.save(p);
        if (free.length > 0) { Availability a = new Availability(); a.setUser(u); a.setTravelKm(0); a.getDates().addAll(List.of(free)); plans.save(a); }
        return u;
    }
    private Event event(String title, EventStatus st, Instant start, int seats, int buffer) {
        Event e = new Event();
        e.setTitle(title); e.setVenue("Lake"); e.setZone(zone); e.setCapacity(seats); e.setBuffer(buffer); e.setStatus(st);
        e.setStartAt(start); e.setEndAt(start.plus(3, ChronoUnit.HOURS)); e.setApplyDeadline(st == EventStatus.PUBLISHED ? Instant.now().plus(3, ChronoUnit.HOURS) : Instant.now().minus(1, ChronoUnit.HOURS));
        return events.save(e);
    }
    private EventApplication yes(Event e, User s, ApplicationStatus st, Integer rank) {
        EventApplication a = new EventApplication();
        a.setEvent(e); a.setStudent(s); a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(st); a.setPriorityRank(rank); a.setEagerness(Eagerness.MEDIUM);
        return apps.save(a);
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) { return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail())); }
    private ResultActions send(MockHttpServletRequestBuilder b, User u, String body) throws Exception { return mvc.perform(as(b.contentType(MediaType.APPLICATION_JSON).content(body), u)); }
    private ResultActions answer(Event e, User s, String r) throws Exception { return send(post("/api/student/events/" + e.getId() + "/respond"), s, "{\"response\":\"" + r + "\"}"); }
    private ResultActions days(User s, String body) throws Exception { return send(put("/api/student/availability"), s, body).andExpect(status().isOk()); }
    private EventApplication app(Event e, User s) { return apps.findByEventAndStudent(e, s).orElseThrow(); }
    private List<Notification> notes(User u, String type) { return notes.findByUserIdOrderByIdDesc(u.getId()).stream().filter(n -> n.getType().equals(type)).toList(); }
    private String fit(Event e, User s) throws Exception {
        String json = mvc.perform(as(get("/api/student/events"), s)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        List<String> f = com.jayway.jsonpath.JsonPath.read(json, "$[?(@.id==" + e.getId() + ")].availability");
        return f.isEmpty() ? null : f.get(0);
    }

    // ---------- the calendar ----------

    @Test
    void aWeekdayRepeatsAndOneDayCanBeSwitchedOff() throws Exception {
        User s = student("Weekend");
        LocalDate sat = Ist.today().plusDays(2).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY)), next = sat.plusWeeks(1), sun = sat.plusDays(1);
        days(s, "{\"dates\":[],\"repeat\":[\"SATURDAY\"],\"off\":[\"" + sat + "\",\"" + sun + "\"]}")
                .andExpect(jsonPath("$.off", contains(sat.toString())));                       // a Sunday does not repeat, so there is nothing to switch off
        Event a = event("Exam Saturday", EventStatus.PUBLISHED, at(sat, 9), 5, 0), b = event("Next Saturday", EventStatus.PUBLISHED, at(next, 9), 5, 0);
        assertEquals("NOT_FREE", fit(a, s)); assertEquals("FREE", fit(b, s));
        days(s, "{\"off\":[]}").andExpect(jsonPath("$.repeat", contains("SATURDAY")));
        assertEquals("FREE", fit(a, s));
        // ticking a day that was off wins over the off day
        days(s, "{\"dates\":[\"" + sat + "\"],\"off\":[\"" + sat + "\"]}").andExpect(jsonPath("$.off", empty())).andExpect(jsonPath("$.dates", contains(sat.toString())));
    }

    @Test
    void aPageLeftOpenOvernightStillSavesEverythingElse() throws Exception {
        User s = student("Night owl");
        days(s, "{\"dates\":[\"" + day(-1) + "\",\"" + day(3) + "\",\"" + day(45) + "\"]}").andExpect(jsonPath("$.dates", contains(day(3).toString())));
    }

    @Test
    void aDayBeyondTheCalendarIsUnknownNotNo() throws Exception {
        User s = student("Planner", day(5));
        assertEquals("UNKNOWN", fit(event("Later", EventStatus.PUBLISHED, at(day(40), 9), 5, 0), s));
        assertEquals("NOT_FREE", fit(event("Soon", EventStatus.PUBLISHED, at(day(6), 9), 5, 0), s));
        assertEquals("FREE", fit(event("Ticked", EventStatus.PUBLISHED, at(day(5), 9), 5, 0), s));
    }

    @Test
    void sayingYesTicksTheDayButNeverStartsAPlan() throws Exception {
        User planned = student("Planned", day(5)), fresh = student("Fresh");
        Event e = event("Yes day", EventStatus.PUBLISHED, at(day(8), 9), 5, 0);
        answer(e, planned, "ACCEPTED").andExpect(status().isOk()).andExpect(jsonPath("$.availability").value("FREE"));
        answer(e, fresh, "ACCEPTED").andExpect(status().isOk()).andExpect(jsonPath("$.availability").value("UNKNOWN"));   // or all other days would turn into "not free"
        mvc.perform(as(get("/api/student/availability"), planned)).andExpect(jsonPath("$.dates", contains(day(5).toString(), day(8).toString())));
        mvc.perform(as(get("/api/student/availability"), fresh)).andExpect(jsonPath("$.set").value(false));
    }

    @Test
    void ourYesFollowsThePlanAndTheStudentsOwnYesStays() throws Exception {
        User s = student("Hands free", day(5), day(6));
        send(put("/api/student/auto"), s, "{\"on\":true}").andExpect(status().isOk());
        Event own = event("Own yes", EventStatus.PUBLISHED, at(day(6), 9), 5, 0);
        answer(own, s, "ACCEPTED").andExpect(status().isOk());
        String made = send(post("/api/office/events"), office, "{\"title\":\"Palm seeds\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"venue\":\"Lake\",\"zone\":\"" + zone + "\",\"startAt\":\"" + at(day(5), 9) + "\",\"capacity\":5}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long id = Long.parseLong(made.replaceAll("(?s).*?\"id\":(\\d+).*", "$1"));
        mvc.perform(as(post("/api/office/events/" + id + "/publish"), office)).andExpect(status().isOk());
        Event e = events.findById(id).orElseThrow();
        assertTrue(app(e, s).isAutoJoined());
        assertEquals(1, notes(s, "AUTO_JOINED").size()); assertTrue(notes(s, "EVENT_PUBLISHED").isEmpty(), "one message, not two");
        assertTrue(notes(s, "AUTO_JOINED").get(0).getMessage().startsWith("We said yes to Palm seeds for you: "), notes(s, "AUTO_JOINED").get(0).getMessage());
        // the day is not free any more: our yes goes, the student's own yes stays until they say so
        days(s, "{\"dates\":[\"" + day(9) + "\"]}").andExpect(jsonPath("$.takenBack", contains("Palm seeds")));
        assertTrue(apps.findByEventAndStudent(e, s).isEmpty());
        assertEquals(ApplicationResponse.ACCEPTED, app(own, s).getResponse());
        // free again: we say yes again
        days(s, "{\"dates\":[\"" + day(5) + "\"]}").andExpect(jsonPath("$.joined", contains("Palm seeds")));
        assertTrue(app(e, s).isAutoJoined());
        // the student says no themselves: that is never changed
        answer(e, s, "DECLINED").andExpect(status().isOk());
        days(s, "{\"dates\":[\"" + day(5) + "\",\"" + day(7) + "\"]}").andExpect(jsonPath("$.joined", empty()));
        assertEquals(ApplicationResponse.DECLINED, app(e, s).getResponse());
    }

    @Test
    void aNoWorksUntilTheSeatsAreGiven() throws Exception {
        User s = student("Changed plans", day(8)), other = student("Other", day(8));
        Event e = event("Closed", EventStatus.APPLICATIONS_CLOSED, at(day(8), 9), 1, 0);
        yes(e, s, ApplicationStatus.APPLIED, null);
        answer(e, other, "ACCEPTED").andExpect(status().isConflict());
        answer(e, other, "DECLINED").andExpect(status().isConflict());
        answer(e, s, "DECLINED").andExpect(status().isOk());
        assertEquals(ApplicationStatus.WITHDRAWN, app(e, s).getStatus());
        answer(e, s, "ACCEPTED").andExpect(status().isConflict());
    }

    @Test
    void theSeatsAreGivenEvenWhenSomebodyClosedByHandAndForgot() {
        User s = student("Waiting for an answer", day(8));
        Event e = event("Closed early", EventStatus.APPLICATIONS_CLOSED, at(day(8), 9), 1, 0), later = event("Closed, still time", EventStatus.APPLICATIONS_CLOSED, at(day(9), 9), 1, 0);
        yes(e, s, ApplicationStatus.APPLIED, null); yes(later, s, ApplicationStatus.APPLIED, null);
        later.setApplyDeadline(Instant.now().plus(5, ChronoUnit.HOURS)); events.save(later);
        Event nobody = event("Closed, nobody said yes", EventStatus.APPLICATIONS_CLOSED, at(day(8), 14), 1, 0);
        allocation.closeExpiredAndAllocate();
        assertEquals(ApplicationStatus.SELECTED, app(e, s).getStatus());
        assertEquals(EventStatus.ALLOCATED, events.findById(e.getId()).orElseThrow().getStatus());
        assertEquals(EventStatus.APPLICATIONS_CLOSED, events.findById(later.getId()).orElseThrow().getStatus());        // the closing time everybody was told still counts
        assertEquals(EventStatus.APPLICATIONS_CLOSED, events.findById(nobody.getId()).orElseThrow().getStatus());       // nobody waits for an answer: no invitations by itself
    }

    @Test
    void everybodySeesHowFarItIsAndCanSayTheyAreBack() throws Exception {
        User s = student("No range yet", day(5));
        Availability a = plans.findByUser(s).orElseThrow(); a.setTravelKm(null); plans.save(a);
        Event e = event("Beach", EventStatus.PUBLISHED, at(day(5), 9), 5, 0); e.setVenueLat(13.05); e.setVenueLng(80.28); events.save(e);
        String far = "$[?(@.id==" + e.getId() + ")].distanceKm", mine = "/api/student/travel";
        mvc.perform(as(get("/api/student/events"), s)).andExpect(jsonPath(far, contains(nullValue())));         // no place known at all
        send(put(mine), s, "{\"area\":\"Tambaram\",\"lat\":12.9249,\"lng\":80.1,\"km\":0}").andExpect(status().isOk());
        mvc.perform(as(get("/api/student/events"), s)).andExpect(jsonPath(far, contains(closeTo(24, 2)))).andExpect(jsonPath("$[?(@.id==" + e.getId() + ")].withinRange", contains(true)));
        send(put(mine), s, "{\"lat\":13.0418,\"lng\":80.2341,\"spot\":\"now\"}").andExpect(status().isOk()).andExpect(jsonPath("$.nowUntil").isNotEmpty());
        mvc.perform(as(get("/api/student/events"), s)).andExpect(jsonPath(far, contains(closeTo(5, 1))));
        send(put(mine), s, "{\"spot\":\"clear\"}").andExpect(status().isOk()).andExpect(jsonPath("$.nowUntil").isEmpty()).andExpect(jsonPath("$.homeArea").value("Tambaram"));
    }

    // ---------- one place at a time ----------

    @Test
    void anHourIsNeededBetweenTwoVolunteering() {
        Instant nine = at(day(3), 9), twelve = at(day(3), 12);
        assertTrue(SeatClash.sameTime(nine, twelve, nine, twelve));
        assertTrue(SeatClash.sameTime(nine, twelve, twelve.plus(30, ChronoUnit.MINUTES), at(day(3), 15)));
        assertFalse(SeatClash.sameTime(nine, twelve, at(day(3), 13), at(day(3), 15)));
        assertFalse(SeatClash.sameTime(at(day(3), 13), at(day(3), 15), nine, twelve));
    }

    @Test
    void nobodyGetsTwoSeatsAtTheSameTime() throws Exception {
        LocalDate d = day(8);
        User a = student("A", d), b = student("B", d);
        Event one = event("Plantation", EventStatus.PUBLISHED, at(d, 9), 1, 1), two = event("School visit", EventStatus.PUBLISHED, at(d, 10), 2, 1), evening = event("Phone calls", EventStatus.PUBLISHED, at(d, 17), 2, 0);
        answer(one, a, "ACCEPTED"); for (User u : List.of(a, b)) { answer(two, u, "ACCEPTED"); answer(evening, u, "ACCEPTED"); }     // yes to all three is fine: seats are not given yet
        allocation.run(office, one.getId());
        assertEquals(ApplicationStatus.SELECTED, app(one, a).getStatus());
        allocation.run(office, two.getId());
        assertEquals(ApplicationStatus.NOT_SELECTED, app(two, a).getStatus()); assertNull(app(two, a).getCreditEarned(), "left out, so the credits stay as they were");
        assertEquals(ApplicationStatus.SELECTED, app(two, b).getStatus());
        assertTrue(notes(a, "ALLOCATION_NOT_SELECTED").get(0).getMessage().contains("You have a seat at Plantation at that time"));
        allocation.run(office, evening.getId());
        assertEquals(ApplicationStatus.SELECTED, app(evening, a).getStatus(), "the evening is free");
        // a new one at the same time: told why, until the seat is given back
        Event three = event("Awareness camp", EventStatus.PUBLISHED, at(d, 11), 2, 0);
        mvc.perform(as(get("/api/student/events"), a)).andExpect(jsonPath("$[?(@.id==" + three.getId() + ")].clash", contains("Plantation")));
        answer(three, a, "ACCEPTED").andExpect(status().isConflict()).andExpect(status().reason(containsString("already have a seat at Plantation at that time")));
        answer(one, a, "DECLINED").andExpect(status().isOk());
        answer(three, a, "ACCEPTED").andExpect(status().isOk());
        // the office cannot do it by hand either
        send(post("/api/office/events/" + two.getId() + "/manual-add"), office, "{\"email\":\"" + b.getEmail() + "\",\"reason\":\"x\"}").andExpect(status().isConflict());
    }

    @Test
    void theWaitlistPassesOverSomebodyWhoIsElsewhereThatTime() throws Exception {
        LocalDate d = day(8);
        User seat = student("Seat", d), busy = student("Busy", d), next = student("Next", d), missed = student("Missed", d);
        Event e = event("Drive", EventStatus.ALLOCATED, at(d, 9), 1, 2), other = event("Elsewhere", EventStatus.ALLOCATED, at(d, 9), 1, 0);
        yes(e, seat, ApplicationStatus.SELECTED, 1); yes(e, busy, ApplicationStatus.WAITLISTED, 2); yes(e, next, ApplicationStatus.WAITLISTED, 3); yes(e, missed, ApplicationStatus.NOT_SELECTED, 4);
        yes(other, busy, ApplicationStatus.SELECTED, 1);
        answer(e, seat, "DECLINED").andExpect(status().isOk());
        assertEquals(ApplicationStatus.SELECTED, app(e, next).getStatus()); assertEquals(ApplicationStatus.WAITLISTED, app(e, busy).getStatus());
        // the waitlist is used up: those who said yes and missed out come before anybody new
        answer(e, next, "DECLINED").andExpect(status().isOk());
        assertEquals(ApplicationStatus.SELECTED, app(e, missed).getStatus());
        assertTrue(app(e, missed).isAwaitingConfirm(), "they are asked whether they still can");
    }

    @Test
    void aFullVolunteeringNeverGetsAnExtraStudent() throws Exception {
        LocalDate d = day(8);
        User one = student("One", d), extra = student("Extra", d), wait = student("Wait", d);
        Event e = event("Full", EventStatus.ALLOCATED, at(d, 9), 1, 1);
        yes(e, one, ApplicationStatus.SELECTED, 1); yes(e, extra, ApplicationStatus.SELECTED, null); yes(e, wait, ApplicationStatus.WAITLISTED, 2);   // the office added one more by hand
        answer(e, extra, "DECLINED").andExpect(status().isOk());
        assertEquals(ApplicationStatus.WAITLISTED, app(e, wait).getStatus());
    }

    // ---------- no seat stays empty ----------

    @Test
    void aFreeSeatIsOfferedToStudentsWhoAreFreeAndTheFirstYesHasIt() throws Exception {
        LocalDate d = day(8);
        User seat = student("Seat", d), giver = student("Giver", d), f1 = student("Free one", d), f2 = student("Free two", d), notFree = student("Not free", day(9)), silent = student("Silent"), busy = student("Busy", d), far = student("Far", d);
        Availability a = plans.findByUser(far).orElseThrow(); a.setHomeLat(8.18); a.setHomeLng(77.41); a.setTravelKm(10); plans.save(a);
        Event e = event("Palm seeds", EventStatus.ALLOCATED, at(d, 9), 2, 1); e.setVenueLat(13.01); e.setVenueLng(80.26); e = events.save(e);
        yes(e, seat, ApplicationStatus.SELECTED, 1); yes(e, giver, ApplicationStatus.SELECTED, 2);
        yes(event("Elsewhere", EventStatus.ALLOCATED, at(d, 10), 1, 0), busy, ApplicationStatus.SELECTED, 1);
        assertEquals(0, filler.fill(e.getId(), true, false), "no seat is free");
        mvc.perform(as(get("/api/student/events"), f1)).andExpect(jsonPath("$[?(@.id==" + e.getId() + ")]", hasSize(0)));
        answer(e, giver, "DECLINED").andExpect(status().isOk());

        assertEquals(2, filler.fill(e.getId(), true, false));
        for (User u : List.of(f1, f2)) assertTrue(notes(u, "OPEN_SEAT").get(0).getMessage().startsWith("1 seat is free at Palm seeds: "), "free that day");
        for (User u : List.of(giver, notFree, silent, busy, far)) assertTrue(notes(u, "OPEN_SEAT").isEmpty(), "not asked");
        assertEquals(0, filler.fill(e.getId(), true, false), "nobody is asked twice");
        mvc.perform(as(get("/api/office/events/free"), office)).andExpect(jsonPath("$['" + e.getId() + "'].openSeats").value(1)).andExpect(jsonPath("$['" + e.getId() + "'].asked").value(2));

        // everybody of the zone can see the free seat, also somebody who was not asked
        mvc.perform(as(get("/api/student/events"), silent)).andExpect(jsonPath("$[?(@.id==" + e.getId() + ")].openSeats", contains(1)));
        answer(e, f1, "ACCEPTED").andExpect(status().isOk()).andExpect(jsonPath("$.myStatus").value("SELECTED")).andExpect(jsonPath("$.confirmed").value(true));
        assertNotNull(app(e, f1).getCreditEarned());
        answer(e, f2, "ACCEPTED").andExpect(status().isConflict()).andExpect(status().reason(containsString("Somebody was faster")));
        mvc.perform(as(get("/api/student/events"), f2)).andExpect(jsonPath("$[?(@.id==" + e.getId() + ")]", hasSize(0)));
        answer(e, busy, "ACCEPTED").andExpect(status().isConflict());
        assertEquals(2, apps.countByEventAndStatus(e, ApplicationStatus.SELECTED));
    }

    @Test
    void whoeverWaitedComesBeforeANewOffer() {
        LocalDate d = day(8);
        User missed = student("Missed", d), free = student("Free", d);
        Event e = event("Drive", EventStatus.ALLOCATED, at(d, 9), 1, 0);
        yes(e, missed, ApplicationStatus.NOT_SELECTED, 2);
        assertEquals(1, filler.fill(e.getId(), true, false));
        assertEquals(ApplicationStatus.SELECTED, app(e, missed).getStatus());
        assertTrue(notes(free, "OPEN_SEAT").isEmpty());
    }

    @Test
    void twoHoursBeforeTheStartTheSeatsAreFixed() throws Exception {
        User f = student("Free", day(0), day(1)), wait = student("Wait", day(0), day(1));
        Event e = event("Now", EventStatus.ALLOCATED, Instant.now().plus(90, ChronoUnit.MINUTES), 2, 1);
        yes(e, wait, ApplicationStatus.WAITLISTED, 1);
        assertEquals(0, filler.fill(e.getId(), true, true));
        assertEquals(ApplicationStatus.WAITLISTED, app(e, wait).getStatus(), "nobody gets a seat they could miss without knowing");
        answer(e, f, "ACCEPTED").andExpect(status().isConflict());
    }

    @Test
    void tooFewYesesAsksStudentsWhoAreFreeOnce() throws Exception {
        LocalDate d = day(3);
        User said = student("Said yes", d), free = student("Free", d), no = student("Said no", d), notFree = student("Not free", day(4));
        Event e = event("Palm seeds", EventStatus.PUBLISHED, at(d, 9), 3, 1);
        answer(e, said, "ACCEPTED"); answer(e, no, "DECLINED");
        mvc.perform(as(get("/api/office/events/free"), office)).andExpect(jsonPath("$['" + e.getId() + "'].yes").value(1)).andExpect(jsonPath("$['" + e.getId() + "'].free").value(1)).andExpect(jsonPath("$['" + e.getId() + "'].asked").value(0));
        automation.askFree(); automation.askFree();
        assertEquals(1, notes(free, "STILL_FREE").size());
        assertTrue(notes(free, "STILL_FREE").get(0).getMessage().startsWith("Palm seeds still needs 2 students: "), notes(free, "STILL_FREE").get(0).getMessage());
        for (User u : List.of(said, no, notFree)) assertTrue(notes(u, "STILL_FREE").isEmpty());
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/ask-free"), office)).andExpect(status().isOk()).andExpect(jsonPath("$.asked").value(0));     // the button asks nobody twice either
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/ask-free"), free)).andExpect(status().isForbidden());
    }

    // ---------- seats stay fair when something changes ----------

    @Test
    void aConfirmedSeatStaysAndANewDayAsksAgain() throws Exception {
        LocalDate d = day(9);
        User first = student("First", d), rich = student("Many points", d);
        Event e = event("Drive", EventStatus.PUBLISHED, at(d, 9), 1, 1); e.setLocationLink("https://maps.app.goo.gl/x"); e = events.save(e);
        answer(e, first, "ACCEPTED");
        allocation.run(office, e.getId());
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/confirm"), first)).andExpect(status().isOk());
        yes(e, rich, ApplicationStatus.APPLIED, null);
        Contribution c = new Contribution(); c.setStudent(rich); c.setTitle("t"); c.setDate(LocalDate.now()); c.setCategory(ContributionCategory.OTHER); c.setKind(ContributionKind.OUTSIDE); c.setStatus(ContributionStatus.VERIFIED); contributions.save(c);
        allocation.setPriority(office, e.getId(), "MORE_POINTS");
        allocation.run(office, e.getId());
        assertEquals(ApplicationStatus.SELECTED, app(e, first).getStatus(), "said \"I'm coming\": the seat stays");
        assertEquals(ApplicationStatus.WAITLISTED, app(e, rich).getStatus());
        // the office moves it to the next day
        send(put("/api/office/events/" + e.getId()), office, "{\"title\":\"Drive\",\"venue\":\"Lake\",\"zone\":\"" + zone + "\",\"locationLink\":\"https://maps.app.goo.gl/x\",\"startAt\":\"" + at(d.plusDays(1), 9) + "\",\"endAt\":\"" + at(d.plusDays(1), 12) + "\",\"capacity\":1,\"buffer\":1}")
                .andExpect(status().isOk());
        assertTrue(app(e, first).isAwaitingConfirm(), "\"I'm coming\" was said for the old day");
        assertTrue(notes(first, "EVENT_UPDATED").get(0).getMessage().startsWith("Drive moved to "), notes(first, "EVENT_UPDATED").get(0).getMessage());
        assertEquals(1, notes(first, "EVENT_UPDATED").size()); assertEquals(1, notes(rich, "EVENT_UPDATED").size());
    }

    /** free, busy, tooFar, notFree, unknown and total at that time. Students of other tests (colleges without a zone) are in it too. */
    private Map<String, Integer> check(Instant start, Event moving) throws Exception {
        var r = get("/api/office/availability/check").param("start", start.toString()).param("zones", zone);
        if (moving != null) r.param("event", "" + moving.getId());
        return com.jayway.jsonpath.JsonPath.read(mvc.perform(as(r, office)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$");
    }
    private int freeOn(LocalDate d) throws Exception {
        String json = mvc.perform(as(get("/api/office/availability/heatmap").param("zones", zone), office)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.<List<Integer>>read(json, "$.days[?(@.date=='" + d + "')].free").get(0);
    }

    @Test
    void theBestDayLeavesOutStudentsWhoAlreadyHaveASeat() throws Exception {
        LocalDate d = day(8);
        var before = check(at(d, 10), null); int afternoon = check(at(d, 15), null).get("free"), that = freeOn(d), next = freeOn(day(9));
        User a = student("A", d); student("B", d); student("C", day(9)); student("Silent");
        Event e = event("Plantation " + zone, EventStatus.ALLOCATED, at(d, 9), 5, 0); yes(e, a, ApplicationStatus.SELECTED, 1);
        var now = check(at(d, 10), null);
        Map<String, Integer> more = new TreeMap<>(); now.forEach((k, v) -> more.put(k, v - before.get(k)));
        assertEquals(new TreeMap<>(Map.of("total", 4, "free", 1, "busy", 1, "tooFar", 0, "notFree", 1, "unknown", 1)), more);
        assertEquals(2, check(at(d, 15), null).get("free") - afternoon, "the afternoon is free for both");
        assertEquals(2, check(at(d, 10), e).get("free") - before.get("free"), "moving this one itself: its own seats do not count");
        assertEquals(1, freeOn(d) - that); assertEquals(1, freeOn(day(9)) - next);
        mvc.perform(as(get("/api/office/availability/heatmap").param("zones", zone), office)).andExpect(jsonPath("$.days[?(@.date=='" + d + "')].others[*]", hasItem(e.getTitle())));
    }
}
