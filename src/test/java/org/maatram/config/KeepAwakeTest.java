package org.maatram.config;

import org.junit.jupiter.api.Test;
import java.time.ZonedDateTime;
import static org.junit.jupiter.api.Assertions.*;

class KeepAwakeTest {
    @Test void onlyInTheDaytimeInIndia() {
        assertTrue(KeepAwake.daytime(ZonedDateTime.parse("2026-12-22T23:30:00Z")));     // 5:00 IST
        assertTrue(KeepAwake.daytime(ZonedDateTime.parse("2026-12-23T17:29:00Z")));     // 22:59 IST
        assertFalse(KeepAwake.daytime(ZonedDateTime.parse("2026-12-23T17:30:00Z")));    // 23:00 IST
        assertFalse(KeepAwake.daytime(ZonedDateTime.parse("2026-12-22T23:29:00Z")));    // 4:59 IST
    }
}
