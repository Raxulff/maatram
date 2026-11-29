package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.ProfileStatus;
import org.maatram.model.StudentProfile;
import org.maatram.repository.StudentProfileRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "maatram.seed-students=true")
class StudentSeedTest {
    @Autowired StudentProfileRepository profiles;

    @Test
    void starterStudentsHaveNoPhoneAndNoRealEmailAndStartPending() {
        var seeded = profiles.findAll().stream().filter(p -> p.getUser().getEmail().endsWith("@students.maatram.invalid")).toList();
        assertTrue(seeded.size() >= 40, "the starter students are loaded");
        for (StudentProfile p : seeded) {
            assertNull(p.getPhone(), "no phone number");
            assertNull(p.getUser().getPasswordHash(), "cannot be used to sign in");
            assertEquals(ProfileStatus.PENDING, p.getStatus());
        }
        assertTrue(seeded.stream().anyMatch(p -> p.getName().equals("Jegadheeswaran N") && p.getCollege().equals("J.J.College of Engineering and Technology")));
    }
}
