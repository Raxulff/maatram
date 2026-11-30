package org.maatram.service;

/**
 * One way to compare college and zone names everywhere, so "St. Joseph's Institute of Technology",
 * "St Joseph's Institute Of Technology" and "st josephs institute of technology" are the same college.
 */
public final class Names {
    private Names() {}
    public static String key(String v) {
        if (v == null) return "";
        return v.toLowerCase(java.util.Locale.ROOT)
                .replace("&", " and ")
                .replaceAll("['’`]", "")            // St Joseph's -> st josephs
                .replaceAll("[^\\p{L}\\p{N}]+", " ")       // dots, commas, dashes -> space
                .trim().replaceAll("\\s+", " ");
    }
}
