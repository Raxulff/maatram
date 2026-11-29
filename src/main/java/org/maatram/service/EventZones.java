package org.maatram.service;

/** "Zone 1, Zone 2" style event zones. No zones = everyone; unknown student zone = sees everything. */
public final class EventZones {
    private EventZones() {}
    private static String norm(String v) { return v == null ? "" : v.trim().replaceAll("\\s+", " ").toLowerCase(); }
    public static boolean forZone(String eventZones, String studentZone) {
        if (eventZones == null || eventZones.isBlank() || studentZone == null) return true;
        for (String z : eventZones.split(",")) if (norm(z).equals(norm(studentZone))) return true;
        return false;
    }
}
