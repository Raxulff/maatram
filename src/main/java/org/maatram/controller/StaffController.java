package org.maatram.controller;

import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

/** Official accounts (Office approves them) and the student directory used by Zone in-charge, Anchor and Office. */
@RestController
@RequestMapping("/api/office")
public class StaffController {
    public record WelfareRequest(String note) {}
    public record StudentUpdate(String name, String college, String branch, String degree, VerificationMode verificationMode, String reason,
                                String phone, Integer batchStart, Integer batchEnd, String email) {}
    public record OfficialUpdate(String email, String name, String phone, String college, String zone) {}
    public record ConfirmDelete(String confirm) {}
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.AccountService accounts;

    private final UserRepository users;
    private final StudentProfileRepository profiles;
    private final ContributionRepository contributions;
    private final AuditLogRepository audit;
    @org.springframework.beans.factory.annotation.Autowired private CollegeRepository collegeRepo;
    @org.springframework.beans.factory.annotation.Autowired private EventRepository eventRepo;
    private final org.maatram.service.AuthService authService;

    public StaffController(UserRepository users, StudentProfileRepository profiles, ContributionRepository contributions, AuditLogRepository audit, org.maatram.service.AuthService authService) {
        this.authService = authService; this.users = users; this.profiles = profiles; this.contributions = contributions; this.audit = audit;
    }
    private User actor(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }
    private static ResponseStatusException err(HttpStatus s, String m) { return new ResponseStatusException(s, m); }
    private static String norm(String v) { return org.maatram.service.Names.key(v); }

    // ---------- official accounts: created and managed by the Office only ----------

    public record CreateOfficial(String email, String password, String role, String college, String zone) {}
    public record PasswordReset(String password) {}

    private static String slug(String v) { return norm(v).replaceAll("[^a-z0-9]+", ""); }

    @GetMapping("/staff")
    @PreAuthorize("hasRole('MODERATOR')")
    public List<Map<String, Object>> staff() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (User u : users.officials()) if (u.getRole() != Role.STUDENT) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId()); m.put("email", u.getEmail()); m.put("role", u.getRole());
            m.put("college", u.getCollege()); m.put("zone", u.getZone()); m.put("active", u.getStaffStatus() == null);
            m.put("name", u.getOfficialName()); m.put("phone", u.getOfficialPhone());
            if ("DELETED".equals(u.getStaffStatus()) || org.maatram.service.DemoService.isDemo(u.getEmail())) continue;   // demo tour accounts are not real officials
            out.add(m);
        }
        return out;
    }

    @PostMapping("/staff")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> create(Authentication auth, @RequestBody CreateOfficial r) {
        String email = r.email() == null ? "" : r.email().trim().toLowerCase();
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw err(HttpStatus.BAD_REQUEST, "Enter a valid login email");
        if (r.password() == null || r.password().length() < 8 || r.password().length() > 72) throw err(HttpStatus.BAD_REQUEST, "Password must be 8 to 72 characters");
        Role role;
        switch (r.role() == null ? "" : r.role().trim().toUpperCase()) {
            case "ANCHOR" -> role = Role.ANCHOR;
            case "ZONE_INCHARGE" -> role = Role.ZONE_INCHARGE;
            case "MODERATOR" -> role = Role.MODERATOR;
            default -> throw err(HttpStatus.BAD_REQUEST, "Role must be Moderator, Anchor or Zone in-charge");
        }
        if (users.findByEmail(email).isPresent()) throw err(HttpStatus.CONFLICT, "That login email is already in use");
        User u = new User(email);
        if (role == Role.ANCHOR) {
            if (r.college() == null || r.college().isBlank()) throw err(HttpStatus.BAD_REQUEST, "Enter the college this anchor manages");
            for (User x : users.officials()) if (x.getRole() == Role.ANCHOR && !"DELETED".equals(x.getStaffStatus()) && !org.maatram.service.DemoService.isDemo(x.getEmail()) && slug(x.getCollege()).equals(slug(r.college())))
                throw err(HttpStatus.CONFLICT, "This college already has an anchor");
            u.setCollege(r.college().trim());
        } else if (role == Role.ZONE_INCHARGE) {
            if (r.zone() == null || r.zone().isBlank()) throw err(HttpStatus.BAD_REQUEST, "Enter the zone (for example Zone 1)");
            for (User x : users.officials()) if (x.getRole() == Role.ZONE_INCHARGE && !"DELETED".equals(x.getStaffStatus()) && !org.maatram.service.DemoService.isDemo(x.getEmail()) && slug(x.getZone()).equals(slug(r.zone())))
                throw err(HttpStatus.CONFLICT, "This zone already has an in-charge");
            u.setZone(org.maatram.service.Names.zone(r.zone()));
        }
        u.setRole(role); u.setPasswordHash(authService.hash(r.password()));
        users.save(u);
        audit.save(new AuditLog(actor(auth).getId(), "CREATE_OFFICIAL", "USER", u.getId(), null, role.name(), email));
        return Map.of("id", u.getId(), "email", email, "role", role);
    }

    @PostMapping("/staff/{id}/password")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> resetPassword(Authentication auth, @PathVariable Long id, @RequestBody PasswordReset r) {
        User u = official(id);
        if (r.password() == null || r.password().length() < 8 || r.password().length() > 72) throw err(HttpStatus.BAD_REQUEST, "Password must be 8 to 72 characters");
        u.setPasswordHash(authService.hash(r.password())); u.setSignInsFrom(java.time.Instant.now()); users.save(u);       // whoever knew the old one is signed out
        audit.save(new AuditLog(actor(auth).getId(), "RESET_OFFICIAL_PASSWORD", "USER", u.getId(), null, null, u.getEmail()));
        return Map.of("id", u.getId(), "reset", true);
    }

    @PostMapping("/staff/{id}/active")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> setActive(Authentication auth, @PathVariable Long id, @RequestParam boolean value) {
        User u = official(id);
        if (u.getId().equals(actor(auth).getId())) throw err(HttpStatus.BAD_REQUEST, "You cannot disable your own account");
        u.setStaffStatus(value ? null : "REJECTED"); users.save(u);
        audit.save(new AuditLog(actor(auth).getId(), value ? "ENABLE_OFFICIAL" : "DISABLE_OFFICIAL", "USER", u.getId(), null, null, u.getEmail()));
        return Map.of("id", u.getId(), "active", value);
    }

    /** Office: correct an official's login email, name, phone, college or zone. */
    @PutMapping("/staff/{id}")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> editOfficial(Authentication auth, @PathVariable Long id, @RequestBody OfficialUpdate r) {
        User u = official(id);
        String before = u.getEmail() + " | " + u.getOfficialName() + " | " + u.getOfficialPhone() + " | " + u.getCollege() + " | " + u.getZone();
        if (r.email() != null && !r.email().isBlank()) {
            String em = r.email().trim().toLowerCase();
            if (!em.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw err(HttpStatus.BAD_REQUEST, "Enter a valid login email");
            if (!em.equals(u.getEmail()) && users.findByEmail(em).isPresent()) throw err(HttpStatus.CONFLICT, "That login email is already in use");
            u.setEmail(em);
        }
        if (r.name() != null) u.setOfficialName(r.name().isBlank() ? null : r.name().trim());
        if (r.phone() != null) { String ph = r.phone().replaceAll("[\\s-]", ""); if (!ph.isEmpty() && !ph.matches("\\+?[0-9]{10,13}")) throw err(HttpStatus.BAD_REQUEST, "Enter a valid 10-digit phone number"); u.setOfficialPhone(ph.isEmpty() ? null : ph); }
        if (u.getRole() == Role.ANCHOR && r.college() != null && !r.college().isBlank()) u.setCollege(r.college().trim());
        if (u.getRole() == Role.ZONE_INCHARGE && r.zone() != null && !r.zone().isBlank()) u.setZone(org.maatram.service.Names.zone(r.zone()));
        users.save(u);
        audit.save(new AuditLog(actor(auth).getId(), "EDIT_OFFICIAL", "USER", u.getId(), before, u.getEmail() + " | " + u.getOfficialName() + " | " + u.getOfficialPhone() + " | " + u.getCollege() + " | " + u.getZone(), null));
        return Map.of("id", u.getId(), "updated", true);
    }

    /** Office: delete an official's account (never the signed-in office account itself). Type DELETE to confirm. */
    @PostMapping("/staff/{id}/delete")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> deleteOfficial(Authentication auth, @PathVariable Long id, @RequestBody ConfirmDelete r) {
        if (r == null || !"DELETE".equals(r.confirm())) throw err(HttpStatus.BAD_REQUEST, "Type DELETE to confirm");
        User u = official(id);
        if (u.getId().equals(actor(auth).getId())) throw err(HttpStatus.BAD_REQUEST, "You cannot delete your own account here");
        accounts.delete(u);
        return Map.of("id", id, "deleted", true);
    }

    /** Office: delete a student's account. Their history stays only as anonymous numbers. */
    @PostMapping("/students/{id}/delete")
    @Transactional
    @PreAuthorize("hasRole('MODERATOR')")
    public Map<String, Object> deleteStudent(Authentication auth, @PathVariable Long id, @RequestBody ConfirmDelete r) {
        if (r == null || !"DELETE".equals(r.confirm())) throw err(HttpStatus.BAD_REQUEST, "Type DELETE to confirm");
        StudentProfile p = profiles.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        accounts.delete(p.getUser());
        return Map.of("id", id, "deleted", true);
    }

    public record MessageRequest(String text) {}
    @org.springframework.beans.factory.annotation.Autowired private OfficeMessageRepository messageRepo;
    /** Send a message to my students: an anchor reaches their college, a zone in-charge their zone, the office everyone.
     *  Each student gets a notification, which pops up in the app and reaches their phone if alerts are on. */
    @PostMapping("/messages")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public Map<String, Object> sendMessage(Authentication auth, @RequestBody MessageRequest r) {
        User me = actor(auth);
        String text = r == null || r.text() == null ? "" : r.text().trim();
        if (text.isEmpty()) throw err(HttpStatus.BAD_REQUEST, "Write a message");
        if (text.length() > 800) throw err(HttpStatus.BAD_REQUEST, "Please keep the message under 800 characters");
        String from = switch (me.getRole()) {
            case ANCHOR -> "your anchor" + (me.getOfficialName() != null ? " " + me.getOfficialName() : "");
            case ZONE_INCHARGE -> "your zone in-charge" + (me.getOfficialName() != null ? " " + me.getOfficialName() : "");
            default -> "the Maatram office";
        };
        int n = 0;
        for (StudentProfile p : profiles.findAll()) {
            if (!visible(me, p) || p.getUser().getEmail() == null || p.getUser().getEmail().endsWith("@deleted.maatram.invalid")) continue;
            notificationRepo.save(new Notification(p.getUser().getId(), "OFFICE_ANNOUNCEMENT", null, "Message from " + from + ": " + text));
            n++;
        }
        OfficeMessage m = new OfficeMessage();
        m.setSenderId(me.getId()); m.setText(text); m.setRecipients(n);
        m.setAudience(me.getRole() == Role.ANCHOR ? me.getCollege() : me.getRole() == Role.ZONE_INCHARGE ? me.getZone() : "All students");
        messageRepo.save(m);
        audit.save(new AuditLog(me.getId(), "OFFICE_MESSAGE", "USER", me.getId(), null, n + " students", text));
        return Map.of("sent", n, "audience", m.getAudience());
    }
    @GetMapping("/messages")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public List<OfficeMessage> myMessages(Authentication auth) { return messageRepo.findTop30BySenderIdOrderByIdDesc(actor(auth).getId()); }

    private User official(Long id) {
        User u = users.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Official not found"));
        if (u.getRole() == Role.STUDENT) throw err(HttpStatus.BAD_REQUEST, "Only officials are managed here");
        return u;
    }

    // ---------- student directory ----------

    /** The students this official looks after. Deleted accounts, the demo tour and guests of a practice run are nobody's students. */
    private boolean visible(User actor, StudentProfile p) { return !org.maatram.service.Who.hidden(p.getUser()) && inArea(actor, p); }
    private boolean inArea(User actor, StudentProfile p) {
        return switch (actor.getRole()) {
            case MODERATOR -> true;
            case ZONE_INCHARGE -> norm(zoneOfCollege(p.getCollege())).equals(norm(actor.getZone()));
            case ANCHOR -> norm(p.getCollege()).equals(norm(actor.getCollege()));
            default -> false;
        };
    }

    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CollegeIndex collegeIndex;
    private String zoneOfCollege(String college) { String z = collegeIndex.zoneOf(college); return z == null ? "" : z; }

    /** The first page an anchor or zone in-charge sees: their area, its numbers and who to contact. */
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.AvailabilityService availability;

    @GetMapping("/home")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public Map<String, Object> home(Authentication auth) {
        User me = actor(auth);
        Map<String, Object> out = new LinkedHashMap<>();
        long students = 0, verified = 0, pending = 0, samples = 0;
        Set<String> myColleges = new TreeSet<>();
        List<User> verifiedUsers = new ArrayList<>();
        Map<Long, StudentProfile> mineByUser = new HashMap<>();      // one pass over the students instead of one query per item
        for (StudentProfile p : profiles.findAll()) {
            if (!visible(me, p)) continue;
            mineByUser.put(p.getUser().getId(), p);
            students++; if (org.maatram.service.Who.sample(p.getUser())) samples++; if (p.getStatus() == ProfileStatus.VERIFIED) { verified++; verifiedUsers.add(p.getUser()); } if (p.getStatus() == ProfileStatus.PENDING) pending++;
        }
        out.put("availabilitySet", availability.countSet(verifiedUsers));
        // students who cannot be planned for yet: no travel range or no free days ticked
        List<Map<String, Object>> notReady = notReady(me);
        out.put("notReady", notReady.size()); out.put("notReadyNames", notReady.stream().limit(12).map(m -> m.get("name")).toList());
        long waitingContributions = 0;      // what this official decides: anchors the previous ones, zone in-charges the rest
        for (Contribution c : contributions.findByStatus(ContributionStatus.PENDING)) {
            boolean mine = me.getRole() == Role.MODERATOR || (me.getRole() == Role.ANCHOR ? c.getKind() == ContributionKind.PREVIOUS : c.getKind() != ContributionKind.PREVIOUS);
            if (mine && mineByUser.containsKey(c.getStudent().getId())) waitingContributions++;
        }
        out.put("students", students); out.put("samples", samples); out.put("verified", verified); out.put("pendingProfiles", pending); out.put("pendingContributions", waitingContributions);
        String zone = me.getRole() == Role.ANCHOR ? zoneOfCollege(me.getCollege()) : me.getZone();
        out.put("zone", zone); out.put("college", me.getCollege());
        List<Map<String, Object>> contacts = new ArrayList<>();
        for (User u : users.officials()) {
            if (u.getStaffStatus() != null || u.getId().equals(me.getId()) || org.maatram.service.DemoService.isDemo(u.getEmail())) continue;
            boolean show = (me.getRole() == Role.ANCHOR && u.getRole() == Role.ZONE_INCHARGE && norm(u.getZone()).equals(norm(zone)))
                    || (me.getRole() == Role.ZONE_INCHARGE && u.getRole() == Role.ANCHOR && norm(zoneOfCollege(u.getCollege())).equals(norm(zone)));
            if (!show) continue;
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("role", u.getRole()); c.put("name", u.getOfficialName()); c.put("phone", u.getOfficialPhone()); c.put("email", u.getEmail()); c.put("college", u.getCollege()); c.put("zone", u.getZone());
            contacts.add(c);
        }
        contacts.sort(Comparator.comparing(c -> String.valueOf(c.get("college"))));
        out.put("contacts", contacts);
        if (me.getRole() == Role.ZONE_INCHARGE)
            for (College c : collegeRepo.findAll()) if (norm(c.getZone()).equals(norm(zone))) myColleges.add(c.getName());
        out.put("colleges", myColleges);
        List<Event> planned = eventRepo.real().stream().filter(e -> !e.notHeld()).toList();                // a day that is over is not coming up
        long upcoming = planned.stream().filter(e -> (e.getStatus() == EventStatus.PUBLISHED || e.getStatus() == EventStatus.ALLOCATED || e.getStatus() == EventStatus.ONGOING)
                && org.maatram.service.EventZones.forZone(e.getZone(), zone)).count();
        out.put("activeEvents", upcoming);
        // upcoming events and how many of this official's students said yes / got a seat
        Set<Long> myStudents = mineByUser.keySet();
        List<Map<String, Object>> evs = new ArrayList<>();
        for (Event e : planned) {
            if (!(e.getStatus() == EventStatus.PUBLISHED || e.getStatus() == EventStatus.APPLICATIONS_CLOSED || e.getStatus() == EventStatus.ALLOCATED || e.getStatus() == EventStatus.ONGOING)) continue;
            if (!org.maatram.service.EventZones.forZone(e.getZone(), zone)) continue;
            long accepted = 0, selected = 0, waitlisted = 0;
            for (EventApplication a : applicationRepo.findByEvent(e)) {
                if (!myStudents.contains(a.getStudent().getId())) continue;
                if (a.getResponse() == ApplicationResponse.ACCEPTED) accepted++;
                if (a.getStatus() == ApplicationStatus.SELECTED) selected++;
                if (a.getStatus() == ApplicationStatus.WAITLISTED) waitlisted++;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId()); m.put("title", e.getTitle()); m.put("startAt", e.getStartAt()); m.put("status", e.getStatus()); m.put("venue", e.shownVenue());
            m.put("accepted", accepted); m.put("selected", selected); m.put("waitlisted", waitlisted);
            evs.add(m);
        }
        evs.sort(Comparator.comparing(m -> (java.time.Instant) m.get("startAt")));
        out.put("upcomingEvents", evs);
        return out;
    }

    /** Verified students of this official without a travel range or without any free day ticked. */
    private List<Map<String, Object>> notReady(User me) {
        java.time.LocalDate today = org.maatram.service.AvailabilityService.today();
        Map<Long, Availability> av = new HashMap<>();
        for (Availability a : availabilityRepo.findAll()) av.put(a.getUser().getId(), a);
        List<Map<String, Object>> out = new ArrayList<>();
        for (StudentProfile p : profiles.findByStatus(ProfileStatus.VERIFIED)) {
            if (!visible(me, p)) continue;
            Availability a = av.get(p.getUser().getId());
            boolean noRange = a == null || a.getTravelKm() == null, noDays = a == null || !a.hasUpcoming(today);
            if (!noRange && !noDays) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("userId", p.getUser().getId()); m.put("name", p.getName()); m.put("noRange", noRange); m.put("noDays", noDays);
            out.add(m);
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    private static final Map<Long, java.time.Instant> lastReminder = new java.util.concurrent.ConcurrentHashMap<>();
    /** Anchor / zone in-charge: remind their students who are not ready yet to set their travel range and free days. */
    @PostMapping("/remind-availability")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public Map<String, Object> remind(Authentication auth) {
        User me = actor(auth);
        java.time.Instant last = lastReminder.get(me.getId());
        if (last != null && last.isAfter(java.time.Instant.now().minus(java.time.Duration.ofHours(6))))
            throw err(HttpStatus.TOO_MANY_REQUESTS, "You already sent a reminder in the last 6 hours");
        int sent = 0;
        for (Map<String, Object> m : notReady(me)) {
            boolean noRange = (Boolean) m.get("noRange"), noDays = (Boolean) m.get("noDays");
            String what = noRange && noDays ? "your travel range and the days you are free" : noRange ? "your travel range" : "the days you are free";
            notificationRepo.save(new Notification((Long) m.get("userId"), "AVAILABILITY_REMINDER", null,
                    "Reminder from your " + (me.getRole() == Role.ANCHOR ? "college anchor" : "zone in-charge") + ": set " + what + " in Availability, so we can find volunteering for you."));
            sent++;
        }
        lastReminder.put(me.getId(), java.time.Instant.now());
        audit.save(new AuditLog(me.getId(), "AVAILABILITY_REMINDER", "STUDENTS", null, null, String.valueOf(sent), "Reminder sent"));
        return Map.of("sent", sent);
    }

    @GetMapping("/students")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public List<Map<String, Object>> students(Authentication auth, @RequestParam(required = false) String search,
                                              @RequestParam(required = false) String college) {
        User actor = actor(auth);
        List<Map<String, Object>> out = new ArrayList<>();
        // officials see every student they are responsible for; search narrows the list
        Map<Long, Long> accepted = new HashMap<>();
        for (Contribution c : contributions.findByStatus(ContributionStatus.VERIFIED)) accepted.merge(c.getStudent().getId(), 1L, Long::sum);
        List<StudentProfile> all0 = profiles.findAll(); Map<Long, StudentProfile> who = new HashMap<>();
        for (StudentProfile p : all0) if (p.getStatus() == ProfileStatus.VERIFIED && visible(actor, p)) who.put(p.getUser().getId(), p);
        var accounts = credits.now(null, who, org.maatram.service.VolunteerPoints.byStudent(contributions.accepted()));        // who has waited how long, and who was there last
        for (StudentProfile p : all0) {
            if (!visible(actor, p)) continue;
            String hay = (p.getName() + " " + p.getUser().getEmail() + " " + p.getCollege() + " " + p.getBranch() + " " + p.getDegree()).toLowerCase();
            // every word typed must appear somewhere, in any order and case, so "kumar asha" or "asha vels" still find the student
            boolean all = true;
            if (search != null) for (String w : search.trim().toLowerCase().split("\\s+")) if (!w.isEmpty() && !hay.contains(w)) { all = false; break; }
            if (!all) continue;
            if (college != null && !college.isBlank() && !norm(p.getCollege()).contains(norm(college))) continue;
            long verified = accepted.getOrDefault(p.getUser().getId(), 0L);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId()); m.put("email", p.getUser().getEmail()); m.put("name", p.getName()); m.put("college", p.getCollege());
            m.put("branch", p.getBranch()); m.put("degree", p.getDegree());
            m.put("batch", p.getBatchStart() == null ? null : p.getBatchStart() + "-" + p.getBatchEnd()); m.put("phone", p.getPhone()); m.put("verificationMode", p.getVerificationMode());
            m.put("volunteeringType", p.getVolunteeringType()); m.put("volunteeringDetails", p.getVolunteeringDetails());
            m.put("status", p.getStatus()); m.put("verifiedContributions", verified);
            m.put("welfareNote", p.getWelfareNote()); m.put("sample", org.maatram.service.Who.sample(p.getUser()));
            var a = accounts.get(p.getUser().getId()); if (a != null) { m.put("credits", a.credits()); m.put("rest", a.rest() != null); m.put("seatsHad", a.seats()); m.put("asked", a.asked()); }
            out.add(m);
        }
        return out;
    }

    @org.springframework.beans.factory.annotation.Autowired private EventApplicationRepository applicationRepo;
    @org.springframework.beans.factory.annotation.Autowired private NotificationRepository notificationRepo;
    @org.springframework.beans.factory.annotation.Autowired private AvailabilityRepository availabilityRepo;

    /** One student's full profile for officials: details, travel range, free days, events and every contribution. */
    @GetMapping("/students/{id}")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public Map<String, Object> student(Authentication auth, @PathVariable Long id) {
        StudentProfile p = profiles.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        if (!visible(actor(auth), p)) throw err(HttpStatus.NOT_FOUND, "Student not found");   // never reveal students of other colleges / zones
        User u = p.getUser();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId()); m.put("name", p.getName()); m.put("email", u.getEmail()); m.put("phone", p.getPhone());
        m.put("college", p.getCollege()); m.put("zone", zoneOfCollege(p.getCollege())); m.put("degree", p.getDegree()); m.put("branch", p.getBranch());
        m.put("batch", p.getBatchStart() == null ? null : p.getBatchStart() + "-" + p.getBatchEnd()); m.put("status", p.getStatus());
        m.put("verifiedAt", p.getVerifiedAt());
        m.put("memberSince", u.getCreatedAt()); m.put("welfareNote", p.getWelfareNote());
        var av = availabilityRepo.findByUser(u).orElse(null);
        java.time.LocalDate today = org.maatram.service.AvailabilityService.today();
        m.put("homeArea", av == null ? null : av.getHomeArea()); m.put("travelKm", av == null ? null : av.getTravelKm());
        m.put("freeDays", av == null ? List.of() : av.getDates().stream().filter(d -> !d.isBefore(today)).sorted().map(Object::toString).toList());
        m.put("repeatDays", av == null ? List.of() : av.repeat().stream().map(Enum::name).toList());
        List<Map<String, Object>> cs = new ArrayList<>();
        for (Contribution c : contributions.findByStudent(u)) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("id", c.getId()); x.put("title", c.getTitle()); x.put("category", c.getCategory()); x.put("kind", c.getKind()); x.put("status", c.getStatus());
            x.put("year", c.getYear()); x.put("date", c.getDate()); x.put("place", c.getPlace()); x.put("count", c.getCount()); x.put("period", c.getPeriod());
            x.put("description", c.getDescription()); x.put("proofUrl", c.getProofUrl()); x.put("rejectReason", c.getRejectReason()); x.put("source", c.getSource());
            cs.add(x);
        }
        cs.sort(Comparator.comparing((Map<String, Object> x) -> x.get("year") == null ? 0 : (Integer) x.get("year")).reversed());
        m.put("contributions", cs);
        List<Map<String, Object>> evs = new ArrayList<>();
        for (EventApplication a : applicationRepo.findByStudent(u)) {
            if (a.getEvent().practice()) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("title", a.getEvent().getTitle()); x.put("startAt", a.getEvent().getStartAt()); x.put("eventStatus", a.getEvent().getStatus());
            x.put("status", a.getStatus()); x.put("eagerness", a.getEagerness());
            evs.add(x);
        }
        evs.sort(Comparator.comparing((Map<String, Object> x) -> (java.time.Instant) x.get("startAt")).reversed());
        m.put("events", evs);
        if (p.getStatus() == ProfileStatus.VERIFIED) m.put("account", credits.book(u));                  // the same account the student sees
        return m;
    }
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CreditService credits;

    @org.springframework.beans.factory.annotation.Autowired private AttendanceRepository attendanceRepo;

    /** The students this official is responsible for, as an Excel sheet (same scope as the directory). */
    @GetMapping("/export/students.xlsx")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public org.springframework.http.ResponseEntity<byte[]> studentsXlsx(Authentication auth) {
        User me = actor(auth);
        java.time.LocalDate today = org.maatram.service.Ist.today();
        Map<Long, Integer> points = new HashMap<>();
        for (Contribution c : contributions.findByStatus(ContributionStatus.VERIFIED)) points.merge(c.getStudent().getId(), org.maatram.service.VolunteerPoints.of(c), Integer::sum);
        Map<Long, long[]> att = new HashMap<>();                     // [attended, no-shows]
        for (Attendance a : attendanceRepo.findAll()) {
            if (a.getEvent().practice()) continue;
            long[] x = att.computeIfAbsent(a.getStudent().getId(), k -> new long[2]);
            if (a.completed()) x[0]++;
            if (a.getStatus() == AttendanceStatus.ABSENT) x[1]++;
        }
        Map<Long, Long> lateDrops = new HashMap<>();
        for (EventApplication a : applicationRepo.findByLateDropTrue()) lateDrops.merge(a.getStudent().getId(), 1L, Long::sum);
        Map<Long, Availability> av = new HashMap<>();
        for (Availability a : availabilityRepo.findAll()) av.put(a.getUser().getId(), a);

        String scope = switch (me.getRole()) {
            case ANCHOR -> me.getCollege();
            case ZONE_INCHARGE -> me.getZone();
            default -> "All students";
        };
        org.maatram.service.Excel x = new org.maatram.service.Excel();
        org.maatram.service.Excel.Table t = x.table("Students", "Maatram students - " + scope,
                "Name", "Email", "Phone", "College", "Degree", "Branch", "Batch", "Status", "Points", "Volunteering attended",
                "No-shows", "Late drops", "Free days next 30", "Repeat days", "Travel range km (0 = any distance)");
        List<StudentProfile> mine = new ArrayList<>();
        for (StudentProfile p : profiles.findAll()) if (visible(me, p)) mine.add(p);
        mine.sort(Comparator.comparing((StudentProfile p) -> String.valueOf(p.getCollege()).toLowerCase()).thenComparing(p -> String.valueOf(p.getName()).toLowerCase()));
        for (StudentProfile p : mine) {
            User u = p.getUser();
            long[] a = att.getOrDefault(u.getId(), new long[2]);
            Availability v = av.get(u.getId());
            String email = u.getEmail() == null || u.getEmail().endsWith(".invalid") ? "" : u.getEmail();
            String repeat = v == null ? "" : String.join(", ", v.repeat().stream()
                    .map(d -> d.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)).toList());
            t.row(p.getName(), email, p.getPhone(), p.getCollege(), p.getDegree(), p.getBranch(),
                    p.getBatchStart() == null ? "" : p.getBatchStart() + "-" + p.getBatchEnd(), p.getStatus().name(),
                    points.getOrDefault(u.getId(), 0), a[0], a[1], lateDrops.getOrDefault(u.getId(), 0L),
                    v == null ? 0 : v.freeDaysAhead(today, 30), repeat, v == null ? null : v.getTravelKm());
        }
        return x.download("maatram-students-" + today + ".xlsx");
    }


    private static final Map<ContributionCategory, String> CAT_NAMES = Map.of(
            ContributionCategory.PHYSICAL_VERIFICATION, "Physical verification", ContributionCategory.TELE_VERIFICATION, "Tele verification",
            ContributionCategory.PALM_SEED, "Palm seed plantation", ContributionCategory.SCHOOL_VISIT, "School visit",
            ContributionCategory.SPOC, "SPOC", ContributionCategory.OTHER, "Other volunteering");
    private static String catName(Contribution c) {
        if (c.getSource() == ContributionSource.APP_ATTENDANCE) return "Maatram volunteering (attended)";
        if (c.getKind() == ContributionKind.OUTSIDE) return "Claimed: " + (c.getCategory() == null ? "Other volunteering" : CAT_NAMES.getOrDefault(c.getCategory(), "Other volunteering"));
        return c.getCategory() == null ? "Other volunteering" : CAT_NAMES.getOrDefault(c.getCategory(), c.getCategory().name());
    }
    private static String outcome(EventApplication a, Attendance at) {
        if (at != null && at.completed()) return "Attended";
        if (at != null && at.getStatus() == AttendanceStatus.ABSENT) return "Absent";
        if (a == null) return "";
        return switch (a.getStatus()) {
            case SELECTED -> a.getEvent().getStatus() == EventStatus.COMPLETED ? "No attendance" : "Has a seat";
            case WAITLISTED -> "Waitlist";
            case NOT_SELECTED -> "Not selected";
            case WITHDRAWN -> a.getReleasedAt() != null ? "Seat released (not confirmed)" : "Declined";
            default -> a.getResponse() == ApplicationResponse.ACCEPTED ? "Said yes" : "Declined";
        };
    }

    /** Anchor: every volunteering the college's students took part in, and who went, as one Excel file. */
    @GetMapping("/export/volunteering.xlsx")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public org.springframework.http.ResponseEntity<byte[]> volunteeringXlsx(Authentication auth) {
        User me = actor(auth);
        Map<Long, StudentProfile> mine = new HashMap<>();
        for (StudentProfile p : profiles.findAll()) if (inArea(me, p) && !org.maatram.service.Who.guest(p.getUser())) mine.put(p.getUser().getId(), p);       // deleted accounts stay in the numbers, without a name
        Map<Long, List<EventApplication>> byEvent = new LinkedHashMap<>();
        for (EventApplication a : applicationRepo.findAll()) if (!a.getEvent().practice() && mine.containsKey(a.getStudent().getId())) byEvent.computeIfAbsent(a.getEvent().getId(), k -> new ArrayList<>()).add(a);
        String scope = me.getRole() == Role.ANCHOR ? me.getCollege() : me.getRole() == Role.ZONE_INCHARGE ? me.getZone() : "All colleges";
        org.maatram.service.Excel x = new org.maatram.service.Excel();
        org.maatram.service.Excel.Table sum = x.table("Volunteering", "Volunteering of " + scope,
                "Volunteering", "Date", "Time", "Venue", "Status", "Said yes", "Got a seat", "Attended", "Absent", "Waitlist");
        org.maatram.service.Excel.Table rows = x.table("Who went", "Every student of " + scope + " in each volunteering",
                "Volunteering", "Date", "Student", "College", "Phone", "Outcome", "Seat confirmed");
        List<Event> evs = new ArrayList<>();
        for (Long id : byEvent.keySet()) eventRepo.findById(id).ifPresent(evs::add);
        evs.sort(Comparator.comparing(Event::getStartAt).reversed());
        for (Event e : evs) {
            Map<Long, Attendance> att = new HashMap<>();
            for (Attendance a : attendanceRepo.findByEvent(e)) att.put(a.getStudent().getId(), a);
            long yes = 0, seat = 0, came = 0, absent = 0, wait = 0;
            List<EventApplication> list = byEvent.get(e.getId());
            list.sort(Comparator.comparing(a -> String.valueOf(mine.get(a.getStudent().getId()).getName()).toLowerCase()));
            for (EventApplication a : list) {
                Attendance at = att.get(a.getStudent().getId());
                if (a.getResponse() == ApplicationResponse.ACCEPTED) yes++;
                if (a.getStatus() == ApplicationStatus.SELECTED) seat++;
                if (a.getStatus() == ApplicationStatus.WAITLISTED) wait++;
                if (at != null && at.completed()) came++;
                if (at != null && at.getStatus() == AttendanceStatus.ABSENT) absent++;
                StudentProfile p = mine.get(a.getStudent().getId());
                rows.row(e.getTitle(), e.getStartAt().atZone(org.maatram.service.Ist.ZONE).toLocalDate(), p.getName(), p.getCollege(), p.getPhone(),
                        outcome(a, at), a.getStatus() == ApplicationStatus.SELECTED ? a.isConfirmed() : null);
            }
            boolean hide = e.homeVisit();
            sum.row(e.getTitle(), e.getStartAt().atZone(org.maatram.service.Ist.ZONE).toLocalDate(), new org.maatram.service.Excel.Time(e.getStartAt()),
                    hide ? "Home visit" : e.getVenue(), e.getStatus().name(), yes, seat, came, absent, wait);
        }
        return x.download("maatram-volunteering-" + org.maatram.service.Excel.slug(scope) + "-" + org.maatram.service.Ist.today() + ".xlsx");
    }

    /** One student's full volunteering record: totals, everything they entered, and every Maatram volunteering. */
    @GetMapping("/students/{id}/volunteering.xlsx")
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public org.springframework.http.ResponseEntity<byte[]> studentXlsx(Authentication auth, @PathVariable Long id) {
        StudentProfile p = profiles.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        if (!visible(actor(auth), p)) throw err(HttpStatus.NOT_FOUND, "Student not found");
        User u = p.getUser();
        List<Contribution> cs = new ArrayList<>(contributions.findByStudent(u));
        cs.sort(Comparator.comparing((Contribution c) -> c.getYear() == null ? 0 : c.getYear()).reversed());
        List<EventApplication> apps = new ArrayList<>(applicationRepo.findByStudent(u)); apps.removeIf(a -> a.getEvent().practice());
        apps.sort(Comparator.comparing((EventApplication a) -> a.getEvent().getStartAt()).reversed());

        int points = 0; Map<String, long[]> byKind = new LinkedHashMap<>();       // [entries, count of work, accepted]
        for (Contribution c : cs) {
            long[] k = byKind.computeIfAbsent(catName(c), n -> new long[3]);
            k[0]++; k[1] += c.getCount() == null ? 1 : c.getCount();
            if (c.getStatus() == ContributionStatus.VERIFIED) { k[2]++; points += org.maatram.service.VolunteerPoints.of(c); }
        }
        long attended = 0, absent = 0;
        Map<Long, Attendance> att = new HashMap<>();
        for (EventApplication a : apps) attendanceRepo.findByEventAndStudent(a.getEvent(), u).ifPresent(x -> att.put(a.getEvent().getId(), x));
        for (Attendance a : att.values()) { if (a.completed()) attended++; if (a.getStatus() == AttendanceStatus.ABSENT) absent++; }

        org.maatram.service.Excel x = new org.maatram.service.Excel();
        org.maatram.service.Excel.Pairs s = x.pairs("Summary", p.getName() + " - volunteering record");
        String email = u.getEmail() == null || u.getEmail().endsWith(".invalid") ? "" : u.getEmail();
        s.add("Name", p.getName()).add("College", p.getCollege()).add("Degree", p.getDegree() + " " + p.getBranch())
                .add("Batch", p.getBatchStart() == null ? "" : p.getBatchStart() + "-" + p.getBatchEnd()).add("Phone", p.getPhone()).add("Email", email)
                .add("Status", p.getStatus().name()).gap()
                .add("Volunteering points", points).add("Maatram volunteering attended", attended).add("Absent", absent)
                .add("Said yes to", apps.stream().filter(a -> a.getResponse() == ApplicationResponse.ACCEPTED).count()).gap();
        for (var k : byKind.entrySet()) s.add(k.getKey(), k.getValue()[1] + " done · " + k.getValue()[2] + " of " + k.getValue()[0] + " entries accepted");

        org.maatram.service.Excel.Table t = x.table("Contributions", "Everything " + p.getName() + " entered or earned",
                "Type", "Title", "Year", "Date", "Count", "Place / school", "When (tele)", "Status", "Points", "Proof link", "Reason if returned");
        for (Contribution c : cs)
            t.row(catName(c), c.getTitle(), c.getYear(), c.getDate(), c.getCount(), c.getPlace(), c.getPeriod(), c.getStatus().name(),
                    c.getStatus() == ContributionStatus.VERIFIED ? org.maatram.service.VolunteerPoints.of(c) : 0, c.getProofUrl(), c.getRejectReason());

        org.maatram.service.Excel.Table v = x.table("Maatram volunteering", "Maatram volunteering of " + p.getName(),
                "Volunteering", "Date", "Venue", "Outcome", "Came at", "Eagerness", "Joined automatically");
        for (EventApplication a : apps) {
            Event e = a.getEvent(); Attendance at = att.get(e.getId());
            boolean hide = e.homeVisit() && a.getStatus() != ApplicationStatus.SELECTED;
            v.row(e.getTitle(), e.getStartAt().atZone(org.maatram.service.Ist.ZONE).toLocalDate(), hide ? "Home visit" : e.getVenue(), outcome(a, at),
                    at == null ? null : new org.maatram.service.Excel.Time(at.getCheckInAt()),
                    a.getEagerness() == null ? "" : a.getEagerness().name(), a.isAutoJoined());
        }
        return x.download("maatram-" + org.maatram.service.Excel.slug(p.getName()) + "-volunteering.xlsx");
    }

    /** Zone in-charge / Office: record welfare information about a student. */
    @PutMapping("/students/{id}/welfare")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE')")
    public Map<String, Object> welfare(Authentication auth, @PathVariable Long id, @RequestBody WelfareRequest r) {
        StudentProfile p = profiles.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        if (!visible(actor(auth), p)) throw err(HttpStatus.NOT_FOUND, "Student not found");
        String before = p.getWelfareNote();
        String note = r.note() == null ? null : r.note().trim();
        if (note != null && note.length() > 2000) throw err(HttpStatus.BAD_REQUEST, "Note is too long");
        p.setWelfareNote(note == null || note.isEmpty() ? null : note); profiles.save(p);
        audit.save(new AuditLog(actor(auth).getId(), "WELFARE_NOTE", "STUDENT_PROFILE", p.getId(), before, p.getWelfareNote(), "Welfare update"));
        return Map.of("id", p.getId(), "welfareNote", p.getWelfareNote() == null ? "" : p.getWelfareNote());
    }

    /** Zone in-charge / Office: correct a student's data; every change needs a reason and is audited. */
    @PutMapping("/students/{id}")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE')")
    public Map<String, Object> update(Authentication auth, @PathVariable Long id, @RequestBody StudentUpdate r) {
        StudentProfile p = profiles.findById(id).orElseThrow(() -> err(HttpStatus.NOT_FOUND, "Student not found"));
        if (!visible(actor(auth), p)) throw err(HttpStatus.NOT_FOUND, "Student not found");
        boolean office = actor(auth).getRole() == Role.MODERATOR;
        if (!office && (r.reason() == null || r.reason().isBlank())) throw err(HttpStatus.BAD_REQUEST, "A reason is required");
        String before = p.getName() + " | " + p.getCollege() + " | " + p.getBranch() + " | " + p.getDegree() + " | " + p.getVerificationMode();
        if (office) {                                                   // the office can correct everything
            if (r.phone() != null) { String ph = r.phone().replaceAll("[\\s-]", ""); if (!ph.isEmpty() && !ph.matches("\\+?[0-9]{10,13}")) throw err(HttpStatus.BAD_REQUEST, "Enter a valid 10-digit phone number"); p.setPhone(ph.isEmpty() ? null : ph); }
            if (r.batchStart() != null || r.batchEnd() != null) {
                Integer bs = r.batchStart() != null ? r.batchStart() : p.getBatchStart(), be = r.batchEnd() != null ? r.batchEnd() : p.getBatchEnd();
                if (bs == null || be == null || be <= bs || be - bs > 8) throw err(HttpStatus.BAD_REQUEST, "Enter the batch as two years, for example 2024 to 2028");
                p.setBatchStart(bs); p.setBatchEnd(be);
            }
            if (r.email() != null && !r.email().isBlank()) {
                String em = r.email().trim().toLowerCase();
                if (!em.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw err(HttpStatus.BAD_REQUEST, "Enter a valid email");
                User su = p.getUser();
                if (!em.equals(su.getEmail())) { if (users.findByEmail(em).isPresent()) throw err(HttpStatus.CONFLICT, "That email is already used by another account"); su.setEmail(em); users.save(su); }
            }
        }
        if (r.name() != null && !r.name().isBlank()) p.setName(r.name().trim());
        if (r.college() != null && !r.college().isBlank()) p.setCollege(r.college().trim());
        if (r.branch() != null && !r.branch().isBlank()) p.setBranch(r.branch().trim());
        if (r.degree() != null && !r.degree().isBlank()) p.setDegree(r.degree().trim());
        if (r.verificationMode() != null) p.setVerificationMode(r.verificationMode());
        profiles.save(p);
        String after = p.getName() + " | " + p.getCollege() + " | " + p.getBranch() + " | " + p.getDegree() + " | " + p.getVerificationMode();
        audit.save(new AuditLog(actor(auth).getId(), "EDIT_STUDENT", "STUDENT_PROFILE", p.getId(), before, after, r.reason() == null || r.reason().isBlank() ? "Edited by the office" : r.reason().trim()));
        return Map.of("id", p.getId(), "updated", true);
    }
}
