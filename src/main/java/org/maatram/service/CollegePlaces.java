package org.maatram.service;

import java.util.HashMap;
import java.util.Map;

/** Rough map positions of the partner colleges: a student's college counts as one of their places for travel. */
public final class CollegePlaces {
    private CollegePlaces() {}
    private static final Map<String, double[]> POS = new HashMap<>();
    private static void put(String name, double lat, double lng) { POS.put(Names.key(name), new double[]{lat, lng}); }
    static {
        put("Chennai Institute of Technology", 12.993, 80.093); put("J.N.N Institute of Engineering", 13.283, 80.040);
        put("Rajalakshmi Engineering College", 13.008, 80.004); put("Rajalakshmi Institute of Technology", 13.056, 80.020);
        put("Sri Sairam Engineering College", 12.960, 80.057); put("Sri Sairam Institute of Technology", 12.960, 80.057);
        put("SRM Arts and Science", 12.823, 80.044); put("SRM Easwari Engineering College", 13.032, 80.180);
        put("Velammal Engineering College", 13.150, 80.192); put("Annapoorana Engineering College", 11.629, 78.080);
        put("J.J.College of Engineering and Technology", 10.740, 78.680); put("Jeppiaar Institute of Technology", 12.930, 79.960);
        put("K.S.R. College of Arts and Science for Women", 11.360, 77.830); put("K.S.Rangasamy College of Technology", 11.360, 77.827);
        put("KCG College of Technology", 12.922, 80.229); put("Knowledge Institute of Technology", 11.627, 78.027);
        put("KSR College of Arts and Science", 11.360, 77.830); put("Loyola College of Arts & Science - Mettala", 11.456, 78.306);
        put("M.A.M College of Engineering and Technology", 10.985, 78.730); put("Muthayammal College of Arts & Science", 11.460, 78.190);
        put("Nandha College of Arts and Science", 11.290, 77.620); put("Prince Shri Venkateshwara Padmavathy Engineering College", 12.858, 80.156);
        put("Sri Venkateswaraa College of Technology", 12.950, 79.960); put("SRM TRP Engineering College", 10.942, 78.750);
        put("St Joseph's College of Engineering", 12.871, 80.226); put("St Joseph's Institute of Technology", 12.871, 80.226);
        put("Dr.G. R. Damodaran College of Science", 11.030, 77.030); put("Jeppiaar Engineering College", 12.870, 80.224);
        put("Jeppiaar University", 12.870, 80.224); put("Karpagam Arts and Science College", 10.920, 76.980);
        put("Karpagam College of Engineering", 10.890, 77.020); put("Kumaraguru College of Liberal Arts and Science", 11.080, 76.990);
        put("Kumaraguru College of Technology", 11.079, 76.989); put("Sri Krishna Adithya College of Arts and Science", 10.940, 76.930);
        put("Sri Krishna College of Engineering and Technology", 10.930, 76.960); put("Sri Krishna College of Technology", 10.940, 76.930);
        put("Sathyabama Institute of Science and Technology - Chennai", 12.873, 80.222);
        put("Sathyabama Institute of Science and Technology - Sriperumbudur", 12.960, 79.940);
    }
    /** Position of a college by name (any spelling of it), or null when unknown. */
    public static double[] of(String college) { return POS.get(Names.key(college)); }
}
