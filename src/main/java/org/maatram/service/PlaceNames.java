package org.maatram.service;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** City names people often mistype. Only whole words that cannot mean anything else are corrected. */
public final class PlaceNames {
    private PlaceNames() {}
    private static final Map<String, String> RIGHT = Map.ofEntries(
            Map.entry("cheennai", "Chennai"), Map.entry("chenai", "Chennai"), Map.entry("chennnai", "Chennai"), Map.entry("chenna", "Chennai"), Map.entry("channai", "Chennai"), Map.entry("chinnai", "Chennai"), Map.entry("chennai", "Chennai"),
            Map.entry("coimbatur", "Coimbatore"), Map.entry("coimbatoor", "Coimbatore"), Map.entry("coimbator", "Coimbatore"), Map.entry("coimbatore", "Coimbatore"),
            Map.entry("maduari", "Madurai"), Map.entry("madhurai", "Madurai"), Map.entry("madurai", "Madurai"), Map.entry("trichi", "Trichy"), Map.entry("trichy", "Trichy"),
            Map.entry("selam", "Salem"), Map.entry("salem", "Salem"), Map.entry("vellur", "Vellore"), Map.entry("vellore", "Vellore"), Map.entry("tambram", "Tambaram"), Map.entry("tambaram", "Tambaram"));
    private static final Pattern WORD = Pattern.compile("\\p{L}+");

    public static String tidy(String place) {
        if (place == null) return null;
        Matcher m = WORD.matcher(place.trim().replaceAll("\\s+", " "));
        return m.replaceAll(r -> Matcher.quoteReplacement(RIGHT.getOrDefault(r.group().toLowerCase(java.util.Locale.ROOT), r.group())));
    }
}
