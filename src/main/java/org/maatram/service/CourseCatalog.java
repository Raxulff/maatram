package org.maatram.service;

import java.util.*;

/** Common Tamil Nadu college courses: how many years each takes and its usual branches. Used by the sign-up form. */
public final class CourseCatalog {
    private CourseCatalog() {}

    public record Course(String degree, int years, List<String> branches) {}

    private static final List<String> ENGINEERING = List.of(
            "Computer Science and Engineering", "Electronics and Communication Engineering", "Electrical and Electronics Engineering",
            "Mechanical Engineering", "Civil Engineering", "Information Technology", "Artificial Intelligence and Data Science",
            "Artificial Intelligence and Machine Learning", "Computer Science and Business Systems", "Cyber Security",
            "Electronics and Instrumentation Engineering", "Biomedical Engineering", "Biotechnology", "Chemical Engineering",
            "Aeronautical Engineering", "Automobile Engineering", "Mechatronics Engineering", "Agricultural Engineering", "Other");

    public static final List<Course> ALL = List.of(
            new Course("B.E.", 4, ENGINEERING),
            new Course("B.Tech", 4, List.of("Information Technology", "Artificial Intelligence and Data Science", "Computer Science and Business Systems",
                    "Biotechnology", "Chemical Engineering", "Textile Technology", "Food Technology", "Fashion Technology",
                    "Computer Science and Engineering", "Agricultural Engineering", "Other")),
            new Course("B.Sc", 3, List.of("Computer Science", "Mathematics", "Physics", "Chemistry", "Biotechnology", "Microbiology",
                    "Biochemistry", "Botany", "Zoology", "Visual Communication", "Nutrition and Dietetics", "Psychology",
                    "Information Technology", "Data Science", "Electronics", "Statistics", "Nursing", "Agriculture",
                    "Hotel Management and Catering Science", "Costume Design and Fashion", "Physician Assistant", "Other")),
            new Course("B.Com", 3, List.of("General", "Computer Applications", "Corporate Secretaryship", "Accounting and Finance",
                    "Bank Management", "Professional Accounting", "Information Systems Management", "Marketing Management",
                    "Business Analytics", "Honours", "Other")),
            new Course("BCA", 3, List.of("Computer Applications", "Data Science", "Cloud Computing", "Other")),
            new Course("BBA", 3, List.of("General", "Business Analytics", "Logistics and Shipping", "Retail Management",
                    "Hospital Management", "Aviation Management", "Other")),
            new Course("B.A.", 3, List.of("English", "Tamil", "Economics", "History", "Political Science", "Public Administration",
                    "Sociology", "Journalism and Mass Communication", "Defence and Strategic Studies", "Criminology", "Other")),
            new Course("B.Arch", 5, List.of("Architecture")),
            new Course("B.Pharm", 4, List.of("Pharmacy")),
            new Course("B.Ed", 2, List.of("Mathematics", "Physical Science", "Biological Science", "Tamil", "English",
                    "History", "Computer Science", "Commerce", "Other")),
            new Course("M.E.", 2, List.of("Computer Science and Engineering", "VLSI Design", "Power Electronics and Drives",
                    "Structural Engineering", "Communication Systems", "Embedded Systems", "Manufacturing Engineering",
                    "Thermal Engineering", "Construction Engineering and Management", "Other")),
            new Course("M.Tech", 2, List.of("Information Technology", "Data Science", "Biotechnology", "Computer Science and Engineering",
                    "Artificial Intelligence", "Other")),
            new Course("M.Sc", 2, List.of("Computer Science", "Mathematics", "Physics", "Chemistry", "Biotechnology", "Microbiology",
                    "Biochemistry", "Data Science", "Information Technology", "Psychology", "Zoology", "Botany", "Other")),
            new Course("M.Com", 2, List.of("General", "Computer Applications", "Accounting and Finance", "Other")),
            new Course("M.A.", 2, List.of("English", "Tamil", "Economics", "History", "Public Administration", "Sociology",
                    "Journalism and Mass Communication", "Social Work", "Other")),
            new Course("MBA", 2, List.of("General", "Finance", "Marketing", "Human Resource Management", "Business Analytics",
                    "Operations", "Hospital Management", "Logistics and Supply Chain", "Other")),
            new Course("MCA", 2, List.of("Computer Applications")),
            new Course("Diploma", 3, List.of("Computer Engineering", "Electronics and Communication Engineering",
                    "Electrical and Electronics Engineering", "Mechanical Engineering", "Civil Engineering",
                    "Automobile Engineering", "Information Technology", "Nursing", "Pharmacy", "Other")));

    private static String key(String degree) { return degree == null ? "" : degree.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", ""); }
    private static final Map<String, Integer> YEARS = new HashMap<>();
    static {
        for (Course c : ALL) YEARS.put(key(c.degree()), c.years());
        YEARS.put("mba", 2); YEARS.put("bsc", 3); YEARS.put("be", 4);
    }

    /** Years of study for a degree, matched loosely ("B.E", "be", "B. E." all match); unknown degrees take 4. */
    public static int years(String degree) {
        String k = key(degree);
        Integer y = YEARS.get(k);
        if (y != null) return y;
        String best = null;                     // "B.E. Computer Science" -> the longest known degree it starts with
        for (String d : YEARS.keySet()) if (!d.isEmpty() && k.startsWith(d) && (best == null || d.length() > best.length())) best = d;
        return best == null ? 4 : YEARS.get(best);
    }
}
