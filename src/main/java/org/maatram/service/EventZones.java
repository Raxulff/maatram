package org.maatram.service;

/** "Zone 1, Zone 2" style event zones. No zones = everyone; unknown student zone = sees everything. */
public final class EventZones {
    private EventZones() {}
    private static String norm(String v) { return org.maatram.service.Names.key(v); }
    public static boolean forZone(String eventZones, String studentZone) {
        if (eventZones == null || eventZones.isBlank() || studentZone == null) return true;
        for (String z : eventZones.split(",")) if (norm(z).equals(norm(studentZone))) return true;
        return false;
    }
    /** Do two zone lists have students in common? No zones = everyone. */
    public static boolean share(String a, String b) {
        if (a == null || a.isBlank() || b == null || b.isBlank()) return true;
        for (String z : b.split(",")) if (!z.isBlank() && forZone(a, z)) return true;
        return false;
    }
}
