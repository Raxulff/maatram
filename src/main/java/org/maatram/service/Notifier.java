package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.stereotype.Component;
import java.util.List;

/** Creates in-app notifications for the people who need to act on, or know about, something. */
@Component
public class Notifier {
    private final NotificationRepository notifications;
    private final UserRepository users;

    public Notifier(NotificationRepository notifications, UserRepository users) {
        this.notifications = notifications; this.users = users;
    }

    public void to(User user, String type, Long eventId, String message) {
        notifications.save(new Notification(user.getId(), type, eventId, message));
    }

    private static String norm(String v) { return org.maatram.service.Names.key(v); }

    /** Tells the active anchor(s) of a college that something is waiting for them. */
    public void anchorsOfCollege(String college, String type, String message) {
        for (User u : users.officials())
            if (u.getRole() == Role.ANCHOR && u.getStaffStatus() == null && norm(u.getCollege()).equals(norm(college)))
                to(u, type, null, message);
    }

    @org.springframework.beans.factory.annotation.Autowired private CollegeIndex collegeIndex;
    /** Tells the zone in-charge(s) of the zone this college belongs to. */
    public void zoneInchargesOfCollege(String college, String type, String message) {
        String zone = collegeIndex.zoneOf(college);
        if (zone == null) return;
        for (User u : users.officials())
            if (u.getRole() == Role.ZONE_INCHARGE && u.getStaffStatus() == null && norm(u.getZone()).equals(norm(zone)))
                to(u, type, null, message);
    }

    /**
     * The people who run an event: active zone in-charges of its zone(s) (all of them for an event with no zone)
     * and active moderators.
     */
    public List<User> eventOfficials(Event event) {
        List<User> out = new java.util.ArrayList<>();
        for (User u : users.officials()) {
            if (u.getStaffStatus() != null) continue;
            if (u.getRole() == Role.MODERATOR) out.add(u);
            else if (u.getRole() == Role.ZONE_INCHARGE && u.getZone() != null && !u.getZone().isBlank() && EventZones.forZone(event.getZone(), u.getZone())) out.add(u);
        }
        return out;
    }
}
