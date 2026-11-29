package org.maatram.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.maatram.model.VolunteeringType;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

/** Checks the type-specific details and returns a clean JSON string to store (nothing else is kept). */
public final class VolunteeringValidator {
    private VolunteeringValidator() {}
    public static final Set<String> AREAS = new LinkedHashSet<>(List.of("CHENNAI", "MEDAVAKKAM"));

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static String text(Map<String, Object> d, String key, int max, String label) {
        Object v = d.get(key);
        String s = v == null ? "" : v.toString().trim();
        if (s.isEmpty()) throw bad(label + " is required");
        if (s.length() > max) throw bad(label + " is too long");
        return s;
    }
    private static int whole(Object v, int min, int max, String label) {
        try {
            int n = v instanceof Number num ? num.intValue() : Integer.parseInt(String.valueOf(v).trim());
            if (n < min || n > max) throw bad(label + " must be between " + min + " and " + max);
            return n;
        } catch (NumberFormatException e) { throw bad(label + " must be a whole number"); }
    }

    public static String clean(VolunteeringType type, Map<String, Object> details, ObjectMapper mapper) {
        if (type == null) throw bad("Choose your volunteering");
        Map<String, Object> d = details == null ? Map.of() : details;
        Map<String, Object> out = new LinkedHashMap<>();
        switch (type) {
            case PALM_SEED -> {
                Object raw = d.get("areas");
                if (!(raw instanceof List<?> list) || list.isEmpty()) throw bad("Choose at least one area (Chennai or Medavakkam)");
                List<Map<String, Object>> areas = new ArrayList<>(); Set<String> seen = new HashSet<>();
                for (Object o : list) {
                    if (!(o instanceof Map<?, ?> m)) throw bad("Invalid area entry");
                    String area = String.valueOf(m.get("area")).trim().toUpperCase();
                    if (!AREAS.contains(area)) throw bad("Area must be Chennai or Medavakkam");
                    if (!seen.add(area)) throw bad("Each area can be entered only once");
                    areas.add(Map.of("area", area, "seeds", whole(m.get("seeds"), 1, 1_000_000, "Number of seeds planted")));
                }
                out.put("areas", areas);
            }
            case SCHOOL_VISIT -> {
                out.put("schoolName", text(d, "schoolName", 200, "School name"));
                String date = text(d, "date", 10, "Visit date");
                try { if (LocalDate.parse(date).isAfter(LocalDate.now())) throw bad("Visit date cannot be in the future"); }
                catch (java.time.format.DateTimeParseException e) { throw bad("Visit date is not valid"); }
                out.put("date", date);
            }
            case SPOC -> {
                out.put("college", text(d, "college", 200, "College"));
                out.put("year", whole(d.get("year"), 1990, LocalDate.now().getYear() + 1, "Year"));
            }
            case OTHER -> {
                out.put("name", text(d, "name", 120, "Volunteering name"));
                out.put("description", text(d, "description", 1000, "Description of the volunteering work"));
            }
        }
        try { return mapper.writeValueAsString(out); } catch (Exception e) { throw bad("Invalid details"); }
    }
}
