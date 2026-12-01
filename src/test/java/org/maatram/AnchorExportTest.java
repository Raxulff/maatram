package org.maatram;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Anchors download their college's volunteering, and one student's full record, as Excel. */
@SpringBootTest
@AutoConfigureMockMvc
class AnchorExportTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired StudentProfileRepository profiles;
    @Autowired EventRepository events;
    @Autowired EventApplicationRepository apps;
    @Autowired AttendanceRepository attendance;
    @Autowired ContributionRepository contributions;
    @Autowired JwtService jwt;

    private Workbook fetch(User who, String path, int expected) throws Exception {
        var res = mvc.perform(get(path).header("Authorization", "Bearer " + jwt.createToken(who.getId(), who.getEmail())))
                .andExpect(status().is(expected)).andReturn().getResponse();
        return expected == 200 ? new XSSFWorkbook(new ByteArrayInputStream(res.getContentAsByteArray())) : null;
    }

    @Test
    void anchorDownloadsCollegeVolunteeringAndOneStudent() throws Exception {
        String college = "Export Test College " + UUID.randomUUID().toString().substring(0, 6);
        User anchor = new User(UUID.randomUUID() + "@t.local"); anchor.setRole(Role.ANCHOR); anchor.setCollege(college); anchor = users.save(anchor);
        User otherAnchor = new User(UUID.randomUUID() + "@t.local"); otherAnchor.setRole(Role.ANCHOR); otherAnchor.setCollege("Somewhere Else"); otherAnchor = users.save(otherAnchor);
        User st = new User(UUID.randomUUID() + "@t.local"); st.setRole(Role.STUDENT); st = users.save(st);
        StudentProfile p = new StudentProfile(); p.setUser(st); p.setName("Kavya Export"); p.setCollege(college); p.setBranch("CSE"); p.setDegree("B.E.");
        p.setStatus(ProfileStatus.VERIFIED); p.setPhone("9876543210"); p = profiles.save(p);

        Contribution c = new Contribution(); c.setStudent(st); c.setTitle("Physical verification 2025"); c.setCategory(ContributionCategory.PHYSICAL_VERIFICATION);
        c.setKind(ContributionKind.PREVIOUS); c.setYear(2025); c.setCount(4); c.setStatus(ContributionStatus.VERIFIED); c.setDate(java.time.LocalDate.of(2025, 3, 1));
        contributions.save(c);

        Event e = new Event(); e.setTitle("Lake palm seed drive"); e.setVenue("Adyar"); e.setCapacity(5); e.setBuffer(1);
        e.setStartAt(Instant.now().minus(2, ChronoUnit.DAYS)); e.setEndAt(Instant.now().minus(2, ChronoUnit.DAYS).plus(3, ChronoUnit.HOURS));
        e.setApplyDeadline(Instant.now().minus(4, ChronoUnit.DAYS)); e.setStatus(EventStatus.COMPLETED); e = events.save(e);
        EventApplication a = new EventApplication(); a.setEvent(e); a.setStudent(st); a.setResponse(ApplicationResponse.ACCEPTED);
        a.setStatus(ApplicationStatus.SELECTED); a.setSource(ApplicationSource.ALGORITHM); a.setAppliedAt(Instant.now()); apps.save(a);
        Attendance at = new Attendance(); at.setEvent(e); at.setStudent(st); at.setStatus(AttendanceStatus.PRESENT); at.setMethod(AttendanceMethod.QR);
        at.setCheckInAt(e.getStartAt()); at.setCheckOutAt(e.getEndAt()); attendance.save(at);

        // the college's volunteering: one row for the event, one row for the student
        try (Workbook wb = fetch(anchor, "/api/office/export/volunteering.xlsx", 200)) {
            Sheet sum = wb.getSheet("Volunteering"); assertNotNull(sum);
            assertTrue(text(sum).contains("Lake palm seed drive"));
            Sheet who = wb.getSheet("Who went"); assertNotNull(who);
            assertTrue(text(who).contains("Kavya Export")); assertTrue(text(who).contains("Attended (entry and exit)"));
        }
        // one student's record
        try (Workbook wb = fetch(anchor, "/api/office/students/" + p.getId() + "/volunteering.xlsx", 200)) {
            assertTrue(text(wb.getSheet("Summary")).contains("Kavya Export"));
            assertTrue(text(wb.getSheet("Contributions")).contains("Physical verification"));
            assertTrue(text(wb.getSheet("Maatram volunteering")).contains("Lake palm seed drive"));
        }
        // an anchor of another college cannot download this student, and does not see the event
        fetch(otherAnchor, "/api/office/students/" + p.getId() + "/volunteering.xlsx", 404);
        try (Workbook wb = fetch(otherAnchor, "/api/office/export/volunteering.xlsx", 200)) {
            assertFalse(text(wb.getSheet("Who went")).contains("Kavya Export"));
        }
    }

    private static String text(Sheet s) {
        StringBuilder b = new StringBuilder();
        for (Row r : s) for (Cell c : r) b.append(c.getCellType() == CellType.STRING ? c.getStringCellValue() : c.toString()).append('|');
        return b.toString();
    }
}
