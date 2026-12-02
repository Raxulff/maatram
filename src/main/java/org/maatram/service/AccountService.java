package org.maatram.service;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.EnumSet;

/**
 * Deleting an account. Personal details are wiped and the sign-in stops working at once; the volunteering
 * history stays only as anonymous numbers so event reports still add up. The office (moderator) cannot delete itself.
 */
@Service
public class AccountService {
    private final UserRepository users;
    private final StudentProfileRepository profiles;
    private final EventApplicationRepository applications;
    private final AvailabilityRepository availability;
    private final NotificationRepository notifications;
    private final EventRoleRepository roles;
    private final AuditLogRepository audit;
    private final AllocationService allocation;

    public AccountService(UserRepository users, StudentProfileRepository profiles, EventApplicationRepository applications, AvailabilityRepository availability,
                          NotificationRepository notifications, EventRoleRepository roles, AuditLogRepository audit, AllocationService allocation) {
        this.users = users; this.profiles = profiles; this.applications = applications; this.availability = availability;
        this.notifications = notifications; this.roles = roles; this.audit = audit; this.allocation = allocation;
    }

    @Transactional
    public void delete(User u) {
        if (u.getRole() == Role.MODERATOR) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The office account cannot be deleted");
        // give up every seat and pending answer first, so the next student on the waitlist moves up.
        // Done directly (not through the student's "decline" rules, which can refuse and would undo the whole delete).
        for (EventApplication a : applications.findByStudent(u)) {
            EventStatus s = a.getEvent().getStatus();
            boolean active = EnumSet.of(ApplicationStatus.APPLIED, ApplicationStatus.SELECTED, ApplicationStatus.WAITLISTED).contains(a.getStatus());
            if (!active || s == EventStatus.COMPLETED || s == EventStatus.ONGOING) continue;
            boolean hadSeat = a.getStatus() == ApplicationStatus.SELECTED;
            a.setStatus(ApplicationStatus.WITHDRAWN); a.setResponse(ApplicationResponse.DECLINED);
            applications.save(a);
            if (hadSeat) allocation.promoteNext(a.getEvent(), "Spot freed: account deleted");
        }
        availability.findByUser(u).ifPresent(availability::delete);
        notifications.deleteAll(notifications.findByUserIdOrderByIdDesc(u.getId()));
        roles.deleteAll(roles.findByUser(u));
        profiles.findByUser(u).ifPresent(p -> {
            p.setName("Deleted account"); p.setPhone(null); p.setWelfareNote(null); p.setVolunteeringDetails(null);
            profiles.save(p);
        });
        String old = u.getEmail();
        u.setEmail("deleted-" + u.getId() + "@deleted.maatram.invalid");
        u.setPasswordHash(null); u.setOfficialName(null); u.setOfficialPhone(null);
        if (u.getRole() != Role.STUDENT) { u.setCollege(null); u.setZone(null); }   // frees the college or zone for a new official
        u.setStaffStatus("DELETED");                               // the sign-in filter refuses any account with a staff status
        users.save(u);
        audit.save(new AuditLog(u.getId(), "ACCOUNT_DELETED", "user", u.getId(), old, null, "Deleted by the account owner"));
    }
}
