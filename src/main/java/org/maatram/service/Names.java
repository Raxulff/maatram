package org.maatram.service;

/**
 * One way to compare college and zone names everywhere, so "St. Joseph's Institute of Technology",
 * "St Joseph's Institute Of Technology" and "st josephs institute of technology" are the same college.
 */
public final class Names {
    private Names() {}
    /** The same few hundred names come again and again (every student of every list), so the answer is remembered. */
    private static final java.util.Map<String, String> KNOWN = new java.util.concurrent.ConcurrentHashMap<>();
    public static String key(String v) {
        if (v == null) return "";
        String k = KNOWN.get(v);
        if (k != null) return k;
        k = make(v);
        if (KNOWN.size() > 5000) KNOWN.clear();
        if (v.length() <= 250) KNOWN.put(v, k);
        return k;
    }
    private static String make(String v) {
        return v.toLowerCase(java.util.Locale.ROOT)
                .replace("&", " and ")
                .replaceAll("['’`]", "")            // St Joseph's -> st josephs
                .replaceAll("[^\\p{L}\\p{N}]+", " ")       // dots, commas, dashes -> space
                .trim().replaceAll("\\s+", " ")
                .replaceAll("^zone ?0*(\\d+)$", "zone $1");      // zone2, Zone-2, Zone 02 -> zone 2
    }
    /** How a zone is saved and shown: "zone2", "zone - 2" and "Zone 02" all become "Zone 2". */
    public static String zone(String v) {
        if (v == null) return null;
        String k = key(v);
        if (k.matches("zone \\d+")) return "Zone " + k.substring(5);
        return v.trim().replaceAll("\\s+", " ");
    }
}
