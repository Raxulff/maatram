package org.maatram.controller;

import org.maatram.dto.StudentDtos.DecisionRequest;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api")
public class VerificationController {
    private final UserRepository users;
    private final StudentProfileRepository profiles;
    private final ContributionRepository contributions;
    private final AuditLogRepository audit;
    private final org.maatram.service.Notifier notifier;
    private final CollegeRepository collegeRepo;
    public VerificationController(UserRepository users, StudentProfileRepository profiles,
                                  ContributionRepository contributions, AuditLogRepository audit, org.maatram.service.Notifier notifier, CollegeRepository collegeRepo) {
        this.users=users; this.profiles=profiles; this.contributions=contributions; this.audit=audit; this.notifier=notifier; this.collegeRepo=collegeRepo;
    }
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CollegeIndex collegeIndex;
    private User actor(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }

    private static String norm(String v) { return org.maatram.service.Names.key(v); }
    /** Office sees everything; an anchor only the students of their own college. */
    private boolean canDecide(User actor, User student) {
        if (actor.getRole()==Role.MODERATOR) return true;
        if (actor.getRole()!=Role.ANCHOR) return false;
        return profiles.findByUser(student).map(p -> norm(p.getCollege()).equals(norm(actor.getCollege()))).orElse(false);
    }
    private String zoneOf(User student) {
        return profiles.findByUser(student).map(p -> collegeIndex.zoneOf(p.getCollege())).orElse(null);
    }
    /** The anchor sees their college's contributions, the zone in-charge sees their zone's, the Office sees all. */
    private boolean canSeeContribution(User actor, User student) {
        return switch (actor.getRole()) {
            case MODERATOR -> true;
            case ANCHOR -> canDecide(actor, student);
            case ZONE_INCHARGE -> zoneOf(student) != null && norm(zoneOf(student)).equals(norm(actor.getZone()));
            default -> false;
        };
    }
    /** The college anchor checks the one-time previous contributions; the zone in-charge checks everything after (outside claims). */
    private boolean canDecideContribution(User actor, Contribution c) {
        if (actor.getRole() == Role.MODERATOR) return true;
        if (c.getKind() == ContributionKind.PREVIOUS) return actor.getRole() == Role.ANCHOR && canDecide(actor, c.getStudent());
        return actor.getRole() == Role.ZONE_INCHARGE && canSeeContribution(actor, c.getStudent());
    }
    private void requireDecideContribution(User actor, Contribution c) {
        if (!canDecideContribution(actor, c)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                c.getKind() == ContributionKind.PREVIOUS ? "Previous contributions are checked by the student's college anchor"
                        : "This is checked by the zone in-charge of the student's zone");
    }

    private void requireDecide(User actor, User student) {
        if (!canDecide(actor, student)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You can only review students of your own college");
    }

    @GetMapping("/moderator/profiles/pending")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR')")
    public List<StudentProfile> pendingProfiles(Authentication auth) {
        User actor=actor(auth);
        return profiles.findByStatus(ProfileStatus.PENDING).stream().filter(p -> !org.maatram.service.Who.hidden(p.getUser()) && canDecide(actor,p.getUser())).toList();
    }

    @PostMapping("/moderator/profiles/{id}/verify")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR')")
    public StudentProfile verifyProfile(Authentication auth, @PathVariable Long id, @RequestParam(defaultValue = "false") boolean acceptContributions) {
        StudentProfile profile=profiles.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (profile.getStatus()!=ProfileStatus.PENDING) throw new ResponseStatusException(HttpStatus.CONFLICT,"Profile already decided");
        User actor=actor(auth); requireDecide(actor,profile.getUser()); profile.setStatus(ProfileStatus.VERIFIED); profile.setRejectReason(null); profile.setVerifiedBy(actor.getId()); profile.setVerifiedAt(Instant.now());
        profiles.save(profile);
        int accepted = 0;
        if (acceptContributions)                       // the anchor checked them while reviewing: what is still pending is accepted
            for (Contribution c : contributions.findByStudent(profile.getUser()))
                if (c.getKind() == ContributionKind.PREVIOUS && c.getStatus() == ContributionStatus.PENDING) {
                    c.setStatus(ContributionStatus.VERIFIED); c.setVerifiedBy(actor.getId()); c.setVerifiedAt(Instant.now());
                    c.setVerificationComment("Accepted by the anchor with the profile"); contributions.save(c); accepted++;
                }
        notifier.to(profile.getUser(),"PROFILE_VERIFIED",null,"Your profile is verified." + (accepted > 0 ? " " + accepted + " contribution" + (accepted == 1 ? " was" : "s were") + " accepted." : "") + " Volunteering is open for you now.");
        audit.save(new AuditLog(actor.getId(),"VERIFY_PROFILE","STUDENT_PROFILE",id,"PENDING","VERIFIED","Verified by "+actor.getRole()));
        return profile;
    }

    @PostMapping("/moderator/profiles/{id}/reject")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR')")
    public StudentProfile rejectProfile(Authentication auth, @PathVariable Long id, @RequestBody DecisionRequest request) {
        if (request.reason()==null || request.reason().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reason is required");
        StudentProfile profile=profiles.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (profile.getStatus()!=ProfileStatus.PENDING) throw new ResponseStatusException(HttpStatus.CONFLICT,"Profile already decided");
        User actor=actor(auth); requireDecide(actor,profile.getUser()); profile.setStatus(ProfileStatus.REJECTED); profile.setRejectReason(request.reason().trim()); profile.setVerifiedBy(actor.getId()); profile.setVerifiedAt(Instant.now());
        profiles.save(profile);
        notifier.to(profile.getUser(),"PROFILE_REJECTED",null,"Your profile was sent back: "+request.reason().trim().replaceAll("[.\\s]+$","")+". Correct it in Profile and send it again.");
        audit.save(new AuditLog(actor.getId(),"REJECT_PROFILE","STUDENT_PROFILE",id,"PENDING","REJECTED",request.reason()));
        return profile;
    }

    /** What a reviewer needs to see about a contribution, without exposing the student's account record. */
    private java.util.Map<String, Object> view(Contribution c) {
        StudentProfile p = profiles.findByUser(c.getStudent()).orElse(null);
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("id", c.getId()); m.put("title", c.getTitle()); m.put("description", c.getDescription()); m.put("date", c.getDate());
        m.put("year", c.getYear()); m.put("place", c.getPlace()); m.put("count", c.getCount()); m.put("period", c.getPeriod()); m.put("proofUrl", c.getProofUrl()); m.put("category", c.getCategory()); m.put("kind", c.getKind());
        m.put("status", c.getStatus()); m.put("rejectReason", c.getRejectReason());
        m.put("studentName", p == null ? null : p.getName()); m.put("college", p == null ? null : p.getCollege());
        m.put("batch", p == null || p.getBatchStart() == null ? null : p.getBatchStart() + "-" + p.getBatchEnd());
        m.put("zone", zoneOf(c.getStudent())); m.put("profileId", p == null ? null : p.getId());
        return m;
    }

    @GetMapping("/office/contributions/pending")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public List<java.util.Map<String, Object>> pendingContributions(Authentication auth) {
        User actor=actor(auth);
        // each official sees only what they decide: anchors the previous contributions, zone in-charges the rest
        return contributions.findByStatus(ContributionStatus.PENDING).stream().filter(c -> canDecideContribution(actor, c)).map(this::view).toList();
    }

    @GetMapping("/office/contributions")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public List<Contribution> contributions(Authentication auth,
            @RequestParam(required=false) String status,
            @RequestParam(required=false) String kind,
            @RequestParam(required=false) String search,
            @RequestParam(required=false) String college,
            @RequestParam(required=false) Integer year) {
        User actor=actor(auth);
        return contributions.findAll().stream()
                .filter(c -> canSeeContribution(actor,c.getStudent()))
                .filter(c -> status==null || c.getStatus().name().equalsIgnoreCase(status))
                .filter(c -> kind==null || c.getKind().name().equalsIgnoreCase(kind))
                .filter(c -> search==null || c.getStudent().getEmail().toLowerCase().contains(search.toLowerCase()))
                .filter(c -> college==null || profiles.findByUser(c.getStudent()).map(p ->
                        p.getCollege().toLowerCase().contains(college.toLowerCase())).orElse(false))
                .filter(c -> year==null || profiles.findByUser(c.getStudent()).map(p ->
                        java.util.Objects.equals(p.getYear(), year)).orElse(false))
                .toList();
    }

    @GetMapping("/office/contributions/approved")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public List<Contribution> approvedContributions(Authentication auth) {
        User actor=actor(auth);
        return contributions.findByStatus(ContributionStatus.VERIFIED).stream().filter(c -> canSeeContribution(actor,c.getStudent())).toList();
    }

    @GetMapping("/office/contributions/rejected")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public List<Contribution> rejectedContributions(Authentication auth) {
        User actor=actor(auth);
        return contributions.findByStatus(ContributionStatus.REJECTED).stream().filter(c -> canSeeContribution(actor,c.getStudent())).toList();
    }

    @GetMapping("/office/contributions/{id}")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public Contribution contribution(Authentication auth, @PathVariable Long id) {
        Contribution c=contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Contribution not found"));
        User actor=actor(auth);
        if (!canSeeContribution(actor,c.getStudent())) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Not your college or zone");
        return c;
    }

    @PostMapping("/office/contributions/{id}/verify")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public Contribution verifyContribution(Authentication auth, @PathVariable Long id,
                                           @RequestBody(required=false) DecisionRequest request) {
        Contribution contribution=contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (contribution.getStatus()!=ContributionStatus.PENDING) throw new ResponseStatusException(HttpStatus.CONFLICT,"Contribution already decided");
        User actor=actor(auth); requireDecideContribution(actor,contribution); contribution.setStatus(ContributionStatus.VERIFIED); contribution.setVerifiedBy(actor.getId()); contribution.setRejectReason(null);
        contribution.setVerifiedAt(Instant.now());
        contribution.setVerificationComment(request==null || request.comment()==null || request.comment().isBlank()
                ? "Verified" : request.comment().trim());
        contributions.save(contribution);
        notifier.to(contribution.getStudent(),"CONTRIBUTION_VERIFIED",null,"Your contribution \""+contribution.getTitle()+"\" was verified.");
        audit.save(new AuditLog(actor.getId(),"VERIFY_CONTRIBUTION","CONTRIBUTION",id,"PENDING","VERIFIED",contribution.getVerificationComment()));
        return contribution;
    }

    @PostMapping("/office/contributions/{id}/reject")
    @Transactional
    @PreAuthorize("hasAnyRole('MODERATOR','ZONE_INCHARGE','ANCHOR')")
    public Contribution rejectContribution(Authentication auth, @PathVariable Long id, @RequestBody DecisionRequest request) {
        if (request.reason()==null || request.reason().isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Reason is required");
        Contribution contribution=contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (contribution.getStatus()!=ContributionStatus.PENDING) throw new ResponseStatusException(HttpStatus.CONFLICT,"Contribution already decided");
        User actor=actor(auth); requireDecideContribution(actor,contribution); contribution.setStatus(ContributionStatus.REJECTED); contribution.setVerifiedBy(actor.getId()); contribution.setRejectReason(request.reason());
        contribution.setVerifiedAt(Instant.now());
        contribution.setVerificationComment(request.comment()==null || request.comment().isBlank()
                ? request.reason().trim() : request.comment().trim());
        contributions.save(contribution);
        notifier.to(contribution.getStudent(),"CONTRIBUTION_REJECTED",null,"Your contribution \""+contribution.getTitle()+"\" was rejected: "+request.reason());
        audit.save(new AuditLog(actor.getId(),"REJECT_CONTRIBUTION","CONTRIBUTION",id,"PENDING","REJECTED",request.reason()));
        return contribution;
    }
}
