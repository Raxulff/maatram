package org.maatram;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.AllocationService;
import org.maatram.service.EventAutomation;
import org.maatram.service.Ist;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayInputStream;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** The automatic event flow: seat confirmation, repeating free days, zone in-charge events, event-day jobs, Excel exports. */
@SpringBootTest
@AutoConfigureMockMvc
class AutomationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired NotificationRepository notifications;
    @Autowired CollegeRepository colleges;
    @Autowired AuditLogRepository audit;
    @Autowired EventAutomation automation;
    @Autowired JwtService jwt;

    private User official(Role r, String zone) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); u.setZone(zone); return users.save(u);
    }
    private User student(String name, String college) {
        User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(Role.STUDENT); u = users.save(u);
        StudentProfile p = new StudentProfile();
        p.setUser(u); p.setName(name); p.setCollege(college); p.setBranch("CSE"); p.setDegree("B.E."); p.setYear(2);
        p.setStatus(ProfileStatus.VERIFIED); p.setPhone("9876543210");
        profiles.save(p);
        return u;
    }
    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private Event event(String title, String zone, EventStatus st, Instant start, int capacity, int buffer) {
        Event e = new Event();
        e.setTitle(title); e.setVenue("Community Hall"); e.setZone(zone); e.setCapacity(capacity); e.setBuffer(buffer);
        e.setStartAt(start); e.setEndAt(start.plus(3, ChronoUnit.HOURS));
        e.setApplyDeadline(start.minus(2, ChronoUnit.DAYS)); e.setStatus(st);
        return events.save(e);
    }
    private EventApplication apply(Event e, User s, ApplicationStatus st) {
        EventApplication a = new EventApplication();
        a.setEvent(e); a.setStudent(s); a.setResponse(ApplicationResponse.ACCEPTED); a.setStatus(st);
        a.setEagerness(Eagerness.MEDIUM); a.setSource(ApplicationSource.ALGORITHM); a.setAppliedAt(Instant.now());
        return apps.save(a);
    }
    private EventApplication app(Event e, User s) { return apps.findByEventAndStudent(e, s).orElseThrow(); }
    private List<Notification> notes(User u, String type) {
        return notifications.findByUserIdOrderByIdDesc(u.getId()).stream().filter(n -> n.getType().equals(type)).toList();
    }
    private Workbook xlsx(MockHttpServletRequestBuilder req, User u, String nameStart) throws Exception {
        var res = mvc.perform(as(req, u)).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")))
                .andExpect(header().string("Content-Disposition", allOf(startsWith("attachment; filename=\"" + nameStart), endsWith(".xlsx\""))))
                .andReturn().getResponse();
        return new XSSFWorkbook(new ByteArrayInputStream(res.getContentAsByteArray()));
    }

    // ---------------- seat confirmation ----------------

    @Test
    void confirmByDeadlineFollowsTheStart() {
        Instant now = Instant.now();
        EventApplication a = new EventApplication();
        Event far = new Event(); far.setStartAt(now.plus(5, ChronoUnit.DAYS));
        AllocationService.startConfirm(a, far, now);
        assertEquals(now.plus(48, ChronoUnit.HOURS), a.getConfirmBy());
        assertNull(a.getConfirmedAt());
        Event soon = new Event(); soon.setStartAt(now.plus(30, ChronoUnit.HOURS));      // start-24h is only 6h away -> start-24h
        AllocationService.startConfirm(a, soon, now);
        assertEquals(now.plus(6, ChronoUnit.HOURS), a.getConfirmBy());
        Event today = new Event(); today.setStartAt(now.plus(4, ChronoUnit.HOURS));    // min(now+6h, start-2h)
        AllocationService.startConfirm(a, today, now);
        assertEquals(now.plus(2, ChronoUnit.HOURS), a.getConfirmBy());
        Event now1 = new Event(); now1.setStartAt(now.plus(1, ChronoUnit.HOURS));      // no time left: no confirmation needed
        AllocationService.startConfirm(a, now1, now);
        assertNull(a.getConfirmBy()); assertEquals(now, a.getConfirmedAt());
    }

    @Test
    void selectedStudentsConfirmOrTheSeatMovesOn() throws Exception {
        User mod = official(Role.MODERATOR, null);
        User s1 = student("Seat One", "Conf College"), s2 = student("Seat Two", "Conf College"), s3 = student("Seat Three", "Conf College");
        Event e = event("Confirm drive", null, EventStatus.APPLICATIONS_CLOSED, Instant.now().plus(5, ChronoUnit.DAYS), 1, 1);
        for (User s : List.of(s1, s2, s3)) apply(e, s, ApplicationStatus.APPLIED);
        mvc.perform(as(post("/api/office/events/" + e.getId() + "/run-allocation"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.selected").value(1)).andExpect(jsonPath("$.waitlisted").value(1));

        User seat = null, wait = null;
        for (User s : List.of(s1, s2, s3)) {
            ApplicationStatus st = app(e, s).getStatus();
            if (st == ApplicationStatus.SELECTED) seat = s; else if (st == ApplicationStatus.WAITLISTED) wait = s;
        }
        assertNotNull(seat); assertNotNull(wait);
        EventApplication sel = app(e, seat);
        assertNotNull(sel.getConfirmBy()); assertNull(sel.getConfirmedAt());
        assertTrue(notes(seat, "ALLOCATION_SELECTED").get(0).getMessage().contains("Confirm your seat by"));

        // the student and the office both see that the seat is waiting for confirmation
        mvc.perform(as(get("/api/student/events"), seat)).andExpect(jsonPath("$[?(@.id==" + e.getId() + ")].confirmed", hasItem(false)))
                .andExpect(jsonPath("$[?(@.id==" + e.getId() + ")].confirmBy", hasItem(notNullValue())));
        mvc.perform(as(get("/api/office/events"), mod)).andExpect(jsonPath("$[?(@.id==" + e.getId() + ")].awaitingConfirm", hasItem(1)))
                .andExpect(jsonPath("$[?(@.id==" + e.getId() + ")].confirmed", hasItem(0)));

        // confirming: only a seat holder can, and it is shown at once
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/confirm"), wait)).andExpect(status().isConflict());
        mvc.perform(as(post("/api/student/events/" + e.getId() + "/confirm"), seat)).andExpect(status().isOk())
                .andExpect(jsonPath("$.confirmed").value(true)).andExpect(jsonPath("$.confirmBy").value(nullValue()));
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/applications"), mod))
                .andExpect(jsonPath("$[?(@.studentId==" + seat.getId() + ")].confirmed", hasItem(true)));

        // a confirmed seat is never released, even after the deadline
        sel = app(e, seat); sel.setConfirmBy(Instant.now().minusSeconds(60)); apps.save(sel);
        automation.releaseUnconfirmed();
        assertEquals(ApplicationStatus.SELECTED, app(e, seat).getStatus());

        // not confirmed in time: the seat goes to the waitlisted student, who must confirm in turn
        sel = app(e, seat); sel.setConfirmedAt(null); apps.save(sel);
        automation.releaseUnconfirmed();
        EventApplication released = app(e, seat), promoted = app(e, wait);
        assertEquals(ApplicationStatus.WITHDRAWN, released.getStatus());
        assertNotNull(released.getReleasedAt());
        assertTrue(notes(seat, "SEAT_RELEASED").get(0).getMessage().contains("was not confirmed in time"));
        assertEquals(ApplicationStatus.SELECTED, promoted.getStatus());
        assertNotNull(promoted.getConfirmBy()); assertNull(promoted.getConfirmedAt());
        assertFalse(notes(wait, "PROMOTED").isEmpty());

        // a reminder goes out once when less than 6 hours are left
        promoted.setConfirmBy(Instant.now().plus(2, ChronoUnit.HOURS)); apps.save(promoted);
        automation.remindToConfirm(); automation.remindToConfirm();
        assertNotNull(app(e, wait).getRemindedAt());
        assertEquals(1, notes(wait, "CONFIRM_REMINDER").size());
        assertTrue(notes(wait, "CONFIRM_REMINDER").get(0).getMessage().startsWith("Confirm your seat for Confirm drive by"));
        events.save(withStatus(e, EventStatus.COMPLETED));
    }
    private Event withStatus(Event e, EventStatus st) { Event x = events.findById(e.getId()).orElseThrow(); x.setStatus(st); return x; }

    @Test
    void cantComeLateCountsAsALateDrop() throws Exception {
        User late = student("Late Leaver", "Drop College"), early = student("Early Leaver", "Drop College");
        Event soon = event("Tomorrow drive", null, EventStatus.ALLOCATED, Instant.now().plus(10, ChronoUnit.HOURS), 5, 0);
        Event far = event("Next week drive", null, EventStatus.ALLOCATED, Instant.now().plus(7, ChronoUnit.DAYS), 5, 0);
        apply(soon, late, ApplicationStatus.SELECTED); apply(far, early, ApplicationStatus.SELECTED);
        String decline = "{\"response\":\"DECLINED\"}";
        mvc.perform(as(post("/api/student/events/" + soon.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content(decline), late))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lateDrop").value(true));
        mvc.perform(as(post("/api/student/events/" + far.getId() + "/respond").contentType(MediaType.APPLICATION_JSON).content(decline), early))
                .andExpect(status().isOk()).andExpect(jsonPath("$.lateDrop").value(false));
        assertTrue(app(soon, late).isLateDrop());
        assertFalse(app(far, early).isLateDrop());
        events.saveAll(List.of(withStatus(soon, EventStatus.COMPLETED), withStatus(far, EventStatus.COMPLETED)));
    }

    @Test
    void dayBeforeReminderForConfirmedSeats() {
        User s = student("Day Before", "Remind College"), unconfirmed = student("Not Yet", "Remind College");
        Event e = event("Morning drive", null, EventStatus.ALLOCATED, Instant.now().plus(5, ChronoUnit.HOURS), 5, 0);
        apply(e, s, ApplicationStatus.SELECTED);                       // older rows: no deadline means already fine
        EventApplication u = apply(e, unconfirmed, ApplicationStatus.SELECTED);
        u.setConfirmBy(Instant.now().plus(1, ChronoUnit.HOURS)); apps.save(u);
        automation.dayBefore(); automation.dayBefore();
        List<Notification> n = notes(s, "DAY_BEFORE");
        assertEquals(1, n.size());
        assertTrue(n.get(0).getMessage().matches("(Today|Tomorrow): Morning drive at Community Hall, .*Tap Can't come if your plans changed, so someone else can go\\."), n.get(0).getMessage());
        assertTrue(notes(unconfirmed, "DAY_BEFORE").isEmpty());
        events.save(withStatus(e, EventStatus.COMPLETED));
    }

    // ---------------- repeating free days ----------------

    @Test
    void repeatingWeekdaysCountAsFree() throws Exception {
        User s = student("Weekend Volunteer", "Repeat College"), mod = official(Role.MODERATOR, null);
        LocalDate today = Ist.today();
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"dates\":[],\"repeat\":[\"saturday\"]}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repeat[0]").value("SATURDAY")).andExpect(jsonPath("$.set").value(true));
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"repeat\":[\"FUNDAY\"]}"), s)).andExpect(status().isBadRequest());
        // saving ticked dates without "repeat" keeps the weekly days
        LocalDate ticked = today.plusDays(3);
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"dates\":[\"" + ticked + "\"]}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repeat[0]").value("SATURDAY")).andExpect(jsonPath("$.dates[0]").value(ticked.toString()));
        mvc.perform(as(get("/api/student/availability"), s)).andExpect(jsonPath("$.repeat", contains("SATURDAY")));

        // a Saturday six weeks out (beyond the 30 ticked days) is free; a Sunday is not
        LocalDate sat = today.plusWeeks(6).with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        Event onSat = event("Saturday drive", null, EventStatus.PUBLISHED, sat.atTime(9, 0).atZone(Ist.ZONE).toInstant(), 5, 0);
        Event onSun = event("Sunday drive", null, EventStatus.PUBLISHED, sat.plusDays(1).atTime(9, 0).atZone(Ist.ZONE).toInstant(), 5, 0);
        mvc.perform(as(get("/api/student/events"), s))
                .andExpect(jsonPath("$[?(@.id==" + onSat.getId() + ")].availability", hasItem("FREE")))
                .andExpect(jsonPath("$[?(@.id==" + onSun.getId() + ")].availability", hasItem("NOT_FREE")));

        // the planner's best days count the weekly days
        LocalDate nextSat = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY));
        int idx = (int) ChronoUnit.DAYS.between(today, nextSat);
        mvc.perform(as(get("/api/office/availability/best-days").param("days", "14"), mod)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(14)).andExpect(jsonPath("$[0].date").value(today.toString()))
                .andExpect(jsonPath("$[" + idx + "].weekday").value("SATURDAY"))
                .andExpect(jsonPath("$[" + idx + "].free").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$[" + idx + "].reachable").value(greaterThanOrEqualTo(1)));
        mvc.perform(as(get("/api/office/availability/best-days"), s)).andExpect(status().isForbidden());

        // the weekly nudge skips students with free days and reaches those without, once a week
        User idle = student("Idle Student", "Repeat College");
        automation.nudgeFreeDays(); automation.nudgeFreeDays();
        assertEquals(1, notes(idle, "AVAILABILITY_NUDGE").size());
        assertEquals(EventAutomation.NUDGE, notes(idle, "AVAILABILITY_NUDGE").get(0).getMessage());
        assertTrue(notes(s, "AVAILABILITY_NUDGE").isEmpty());

        // an empty list clears the weekly days but keeps the ticked dates
        mvc.perform(as(put("/api/student/availability").contentType(MediaType.APPLICATION_JSON).content("{\"repeat\":[]}"), s))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repeat.length()").value(0)).andExpect(jsonPath("$.dates[0]").value(ticked.toString()));
        events.deleteAll(List.of(onSat, onSun));
    }

    // ---------------- zone in-charge runs events ----------------

    private String body(String title, String zone, Instant start, String extra) {
        return "{\"title\":\"" + title + "\",\"locationLink\":\"https://maps.app.goo.gl/venue\",\"venue\":\"Lake bund\"" + (zone == null ? "" : ",\"zone\":\"" + zone + "\"")
                + ",\"startAt\":\"" + start + "\",\"capacity\":10" + extra + "}";
    }
    private long id(String json) { return Long.parseLong(json.replaceAll("(?s).*?\"id\":(\\d+).*", "$1")); }

    @Test
    void zoneInchargeRunsTheirOwnZoneEvents() throws Exception {
        User zic = official(Role.ZONE_INCHARGE, "Zone 7"), other = official(Role.ZONE_INCHARGE, "Zone 8"), mod = official(Role.MODERATOR, null);
        Instant start = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        // smart defaults: their zone, closes 48h before, ends 3h after, 30% buffer
        String made = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("Palm seeds", null, start, "")), zic))
                .andExpect(status().isOk()).andExpect(jsonPath("$.zone").value("Zone 7")).andExpect(jsonPath("$.buffer").value(3))
                .andExpect(jsonPath("$.applyDeadline").value(start.minus(48, ChronoUnit.HOURS).toString()))
                .andExpect(jsonPath("$.endAt").value(start.plus(3, ChronoUnit.HOURS).toString()))
                .andReturn().getResponse().getContentAsString();
        long mine = id(made);
        // soon events close 6h before; too soon is refused with a clear message
        Instant soon = Instant.now().plus(30, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        String made2 = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("Soon", null, soon, "")), zic))
                .andExpect(status().isOk()).andExpect(jsonPath("$.applyDeadline").value(soon.minus(6, ChronoUnit.HOURS).toString()))
                .andReturn().getResponse().getContentAsString();
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("Too soon", null, Instant.now().plus(3, ChronoUnit.HOURS), "")), zic))
                .andExpect(status().isBadRequest()).andExpect(status().reason(containsString("starts too soon")));
        // a zone in-charge cannot create events for another zone only
        mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("Elsewhere", "Zone 8", start, "")), zic))
                .andExpect(status().isBadRequest());

        String theirs = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("Zone 8 camp", "Zone 8", start, ",\"buffer\":0")), mod))
                .andExpect(status().isOk()).andExpect(jsonPath("$.buffer").value(0)).andReturn().getResponse().getContentAsString();
        long other8 = id(theirs);
        String open = mvc.perform(as(post("/api/office/events").contentType(MediaType.APPLICATION_JSON).content(body("No zone", null, start, "")), mod))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        long noZone = id(open);

        // own zone: everything works; other zone or no zone: 404; the office sees all
        mvc.perform(as(get("/api/office/events/" + mine), zic)).andExpect(status().isOk());
        mvc.perform(as(get("/api/office/events/" + other8), zic)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/events/" + noZone), zic)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/office/events/" + other8 + "/publish"), zic)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/events/" + other8 + "/applications"), zic)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/events/" + other8 + "/summary"), zic)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/events/" + mine), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/office/events/" + mine), mod)).andExpect(status().isOk());
        mvc.perform(as(get("/api/office/events"), zic)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.id==" + mine + ")].title", hasItem("Palm seeds")))
                .andExpect(jsonPath("$[?(@.id==" + other8 + ")]", hasSize(0)))
                .andExpect(jsonPath("$[?(@.id==" + noZone + ")]", hasSize(0)))
                .andExpect(jsonPath("$[?(@.id==" + mine + ")].awaitingConfirm", hasItem(0)));
        mvc.perform(as(post("/api/office/events/" + mine + "/instructions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"NOTE\",\"urlOrText\":\"Bring a cap\"}"), zic)).andExpect(status().isOk());
        mvc.perform(as(get("/api/office/events/" + mine + "/instructions"), zic)).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        mvc.perform(as(post("/api/office/events/" + mine + "/publish"), zic)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PUBLISHED"));
        mvc.perform(as(get("/api/office/events/" + mine + "/applications"), zic)).andExpect(status().isOk());
        mvc.perform(as(get("/api/office/events/" + mine + "/audit"), zic)).andExpect(status().isOk());
        // students cannot use the office endpoints
        User s = student("Curious", "Any College");
        mvc.perform(as(get("/api/office/events"), s)).andExpect(status().isForbidden());

        for (long id : List.of(mine, id(made2), other8, noZone)) mvc.perform(as(delete("/api/office/events/" + id), mod)).andExpect(status().isOk());
    }

    @Test
    void eventTemplatesForOfficials() throws Exception {
        User zic = official(Role.ZONE_INCHARGE, "Zone 7");
        mvc.perform(as(get("/api/office/event-templates"), zic)).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath("$[*].key", contains("physical_verification", "tele_verification", "palm_seed_plantation", "awareness_camp", "other")))
                .andExpect(jsonPath("$[0].durationHours").isNumber()).andExpect(jsonPath("$[0].capacity").isNumber())
                .andExpect(jsonPath("$[0].buffer").isNumber()).andExpect(jsonPath("$[0].description", containsString("Bring")));
        mvc.perform(as(get("/api/office/event-templates"), student("T", "C"))).andExpect(status().isForbidden());
    }

    // ---------------- event day: open, complete, report, exports ----------------

    @Test
    void eventDayRunsByItselfAndReportsAreReady() throws Exception {
        colleges.save(new College("Automation Test College", "Zone 6"));
        User zic = official(Role.ZONE_INCHARGE, "Zone 6"), stranger = official(Role.ZONE_INCHARGE, "Zone 5"), mod = official(Role.MODERATOR, null);
        User came = student("=HYPERLINK(\"http://x\")", "Automation Test College"), absent = student("Absent Anu", "Automation Test College");
        User walkIn = student("Walk In Wasim", "Automation Test College");
        Event e = event("Awareness camp", "Zone 6", EventStatus.ALLOCATED, Instant.now().plus(30, ChronoUnit.MINUTES), 5, 1);
        apply(e, came, ApplicationStatus.SELECTED); apply(e, absent, ApplicationStatus.SELECTED);

        // attendance opens by itself within the hour before the start
        automation.autoOpen();
        assertEquals(EventStatus.ONGOING, events.findById(e.getId()).orElseThrow().getStatus());
        assertTrue(audit.findByEntityAndEntityIdOrderByIdDesc("event", e.getId()).stream()
                .anyMatch(l -> l.getAction().equals("ATTENDANCE_OPENED_AUTO") && l.getActorId() == null));

        Attendance in = new Attendance(); in.setEvent(e); in.setStudent(came); in.setStatus(AttendanceStatus.PRESENT); in.setMethod(AttendanceMethod.QR);
        in.setCheckInAt(Instant.now()); in.setCheckOutAt(Instant.now()); attendance.save(in);
        Attendance w = new Attendance(); w.setEvent(e); w.setStudent(walkIn); w.setStatus(AttendanceStatus.PRESENT); w.setMethod(AttendanceMethod.MANUAL);
        w.setCheckInAt(Instant.now()); attendance.save(w);

        // not yet 3 hours after the end: still running
        automation.autoComplete();
        assertEquals(EventStatus.ONGOING, events.findById(e.getId()).orElseThrow().getStatus());
        Event x = events.findById(e.getId()).orElseThrow();
        x.setStartAt(Instant.now().minus(7, ChronoUnit.HOURS)); x.setEndAt(Instant.now().minus(4, ChronoUnit.HOURS)); events.save(x);
        automation.autoComplete();
        assertEquals(EventStatus.COMPLETED, events.findById(e.getId()).orElseThrow().getStatus());
        assertEquals(AttendanceStatus.ABSENT, attendance.findByEventAndStudent(e, absent).orElseThrow().getStatus());

        // the zone in-charge and the office are told the report is ready
        String report = "Report ready for Awareness camp: 1 attended (entry and exit), 1 absent, 1 without exit. Download it from Attendance.";
        assertEquals(report, notes(zic, "EVENT_REPORT").get(0).getMessage());
        assertEquals(report, notes(mod, "EVENT_REPORT").get(0).getMessage());
        assertTrue(notes(stranger, "EVENT_REPORT").isEmpty());

        mvc.perform(as(get("/api/office/events/" + e.getId() + "/summary"), zic)).andExpect(status().isOk())
                .andExpect(jsonPath("$.attended").value(1)).andExpect(jsonPath("$.absent").value(1)).andExpect(jsonPath("$.noExit").value(1))
                .andExpect(jsonPath("$.walkIns").value(1)).andExpect(jsonPath("$.selected").value(2)).andExpect(jsonPath("$.confirmed").value(2))
                .andExpect(jsonPath("$.lateDrops").value(0))
                .andExpect(jsonPath("$.byCollege[0].college").value("Automation Test College"))
                .andExpect(jsonPath("$.byCollege[0].attended").value(1)).andExpect(jsonPath("$.byCollege[0].absent").value(1))
                .andExpect(jsonPath("$.absentNames", contains("Absent Anu"))).andExpect(jsonPath("$.noExitNames", contains("Walk In Wasim")));
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/summary"), stranger)).andExpect(status().isNotFound());

        // Excel: roster, full report, students and events
        try (Workbook wb = xlsx(get("/api/office/events/" + e.getId() + "/roster.xlsx"), zic, "maatram-roster-" + e.getId())) {
            Sheet sh = wb.getSheet("Roster");
            assertEquals("List", sh.getRow(3).getCell(0).getStringCellValue());
            assertEquals(2, sh.getLastRowNum() - 3);
            assertEquals(1.0, sh.getRow(4).getCell(1).getNumericCellValue());
            assertNotNull(sh.getPaneInformation()); assertTrue(sh.getPaneInformation().isFreezePane());
        }
        mvc.perform(as(get("/api/office/events/" + e.getId() + "/roster.xlsx"), stranger)).andExpect(status().isNotFound());
        try (Workbook wb = xlsx(get("/api/office/events/" + e.getId() + "/report.xlsx"), mod, "maatram-report-" + e.getId())) {
            assertNotNull(wb.getSheet("Summary")); assertNotNull(wb.getSheet("Attendance")); assertNotNull(wb.getSheet("By college"));
            assertEquals(3, wb.getSheet("Attendance").getLastRowNum() - 3);         // two seats + one walk-in
            assertEquals("Automation Test College", wb.getSheet("By college").getRow(4).getCell(0).getStringCellValue());
        }
        try (Workbook wb = xlsx(get("/api/office/export/students.xlsx"), zic, "maatram-students-")) {
            Sheet sh = wb.getSheet("Students");
            assertEquals("Name", sh.getRow(3).getCell(0).getStringCellValue());
            boolean found = false;
            for (int r = 4; r <= sh.getLastRowNum(); r++) {
                Cell c = sh.getRow(r).getCell(0);
                if (c.getStringCellValue().startsWith("=HYPERLINK")) {
                    found = true;
                    assertEquals(CellType.STRING, c.getCellType());            // stored as text, never as a formula
                    assertTrue(c.getCellStyle().getQuotePrefixed());
                    assertEquals(1.0, sh.getRow(r).getCell(9).getNumericCellValue());   // events attended (entry+exit)
                }
                assertEquals("Automation Test College", sh.getRow(r).getCell(3).getStringCellValue());   // only this zone's students
            }
            assertTrue(found);
        }
        try (Workbook wb = xlsx(get("/api/office/reports/events.xlsx"), mod, "maatram-events-")) {
            assertEquals("Event", wb.getSheet("Events").getRow(3).getCell(0).getStringCellValue());
        }
        mvc.perform(as(get("/api/office/reports/events.xlsx"), zic)).andExpect(status().isForbidden());
    }
}
