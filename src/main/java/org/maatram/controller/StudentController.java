package org.maatram.controller;

import jakarta.validation.Valid;
import org.maatram.dto.StudentDtos.*;
import org.maatram.model.Contribution;
import org.maatram.model.StudentProfile;
import org.maatram.model.User;
import org.maatram.repository.UserRepository;
import org.maatram.service.StudentService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.maatram.model.ContributionStatus;
import org.maatram.model.ProfileStatus;
import org.maatram.repository.StudentProfileRepository;
import org.maatram.repository.ContributionRepository;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/student")
@PreAuthorize("hasRole('STUDENT')")
public class StudentController {
    private final UserRepository users;
    private final StudentService service;
    private final ContributionRepository contributions;
    private final StudentProfileRepository profiles;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.SpocService spocService;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.CollegeRepository collegeRepo;
    public StudentController(UserRepository users, StudentService service, ContributionRepository contributions,
                             StudentProfileRepository profiles) {
        this.users=users; this.service=service; this.contributions=contributions; this.profiles=profiles;
    }
    private User current(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }

    @PostMapping("/profile")
    public StudentProfile createProfile(Authentication auth, @Valid @RequestBody ProfileRequest request) {
        return service.createProfile(current(auth),request);
    }
    /** Anchor, zone in-charge and zone for the student's college: nothing to type, it follows the college. */
    @GetMapping("/contacts")
    public Map<String,Object> contacts(Authentication authentication) {
        User me=users.findByEmail(authentication.getName()).orElseThrow();
        var profile=profiles.findByUser(me).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Profile not found"));
        String want=norm(profile.getCollege());
        Map<String,Object> out=new java.util.LinkedHashMap<>();
        String zone=collegeRepo.findAll().stream().filter(c->norm(c.getName()).equals(want)).map(org.maatram.model.College::getZone).findFirst().orElse(null);
        out.put("zone",zone);
        out.put("memberSince",me.getCreatedAt());
        out.put("verifiedOn",profile.getVerifiedAt());
        out.put("verifiedBy",profile.getVerifiedBy()==null?null:users.findById(profile.getVerifiedBy()).map(this::label).orElse(null));
        out.put("anchor",users.findAll().stream().filter(u->u.getRole()==org.maatram.model.Role.ANCHOR && u.getStaffStatus()==null && norm(u.getCollege()).equals(want))
                .map(this::label).findFirst().orElse(null));
        out.put("zoneIncharge",zone==null?null:users.findAll().stream().filter(u->u.getRole()==org.maatram.model.Role.ZONE_INCHARGE && u.getStaffStatus()==null && norm(u.getZone()).equals(norm(zone)))
                .map(this::label).findFirst().orElse(null));
        return out;
    }
    private String label(User u) { return u.getOfficialName()!=null ? u.getOfficialName() : u.getEmail(); }
    private static String norm(String v) { return v==null ? "" : v.trim().replaceAll("\\s+"," ").toLowerCase(); }

    public record EmailChange(String newEmail, String code) {}

    @PostMapping("/email")
    public Map<String,Object> changeEmail(Authentication auth, @RequestBody EmailChange r) {
        User user=current(auth);
        String token=service.changeEmail(user,r.newEmail(),r.code());
        return Map.of("email",user.getEmail(),"token",token);
    }

    @PutMapping("/profile")
    public StudentProfile updateProfile(Authentication auth, @Valid @RequestBody ProfileRequest request) {
        return service.updateProfile(current(auth),request);
    }
    /** Who to contact about verification: the anchor(s) of the student's own college. */
    @GetMapping("/anchor")
    public java.util.List<java.util.Map<String,String>> myAnchor(org.springframework.security.core.Authentication authentication) {
        User me=users.findByEmail(authentication.getName()).orElseThrow();
        var profile=profiles.findByUser(me).orElse(null);
        java.util.List<java.util.Map<String,String>> out=new java.util.ArrayList<>();
        if (profile==null) return out;
        String want=profile.getCollege().trim().replaceAll("\\s+"," ").toLowerCase();
        for (User u: users.findAll()) if (u.getRole()==org.maatram.model.Role.ANCHOR && u.getStaffStatus()==null && u.getCollege()!=null
                && u.getCollege().trim().replaceAll("\\s+"," ").toLowerCase().equals(want))
            out.add(java.util.Map.of("email",u.getEmail(),"college",u.getCollege()));
        return out;
    }

    @GetMapping("/profile")
    public StudentProfile getProfile(Authentication auth) { return service.getProfile(current(auth)); }
    @PostMapping("/contributions")
    public Contribution createContribution(Authentication auth, @Valid @RequestBody ContributionRequest request) {
        return service.createContribution(current(auth),request);
    }
    /** The college years this student can report work for. */
    @GetMapping("/contributions/years")
    public List<Integer> years(Authentication auth) { return service.collegeYears(current(auth)); }
    /** All cards of the contribution wizard, saved together. */
    @PostMapping("/contributions/batch")
    public List<Contribution> createBatch(Authentication auth, @Valid @RequestBody BatchRequest request) {
        return service.createBatch(current(auth), request);
    }
    @GetMapping("/contributions")
    public List<Contribution> getContributions(Authentication auth) { return service.getOwnContributions(current(auth)); }
    @GetMapping("/contributions/{id}")
    public Contribution getContribution(Authentication auth, @PathVariable Long id) {
        Contribution contribution=contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Contribution not found"));
        if (!contribution.getStudent().getId().equals(current(auth).getId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot access another student's contribution");
        return contribution;
    }
    @PutMapping("/contributions/{id}")
    @Transactional
    public Contribution updateContribution(Authentication auth, @PathVariable Long id, @Valid @RequestBody ContributionRequest request) {
        Contribution contribution=contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Contribution not found"));
        User user=current(auth);
        if (!contribution.getStudent().getId().equals(user.getId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot edit another student's contribution");
        if (contribution.getStatus()!=ContributionStatus.PENDING)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Only pending contributions can be edited");
        contribution.setTitle(request.title()); contribution.setDescription(request.description());
        contribution.setDate(request.date()); contribution.setProofUrl(request.proofUrl());
        return contributions.save(contribution);
    }
    @DeleteMapping("/contributions/{id}")
    @Transactional
    public Map<String,Object> deleteContribution(Authentication auth, @PathVariable Long id) {
        Contribution contribution=contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Contribution not found"));
        User user=current(auth);
        if (!contribution.getStudent().getId().equals(user.getId()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot delete another student's contribution");
        if (contribution.getStatus()!=ContributionStatus.PENDING)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Only pending contributions can be deleted");
        contributions.delete(contribution);
        return Map.of("deleted",true,"id",id);
    }
    @GetMapping("/dashboard")
    public Map<String,Object> dashboard(Authentication auth) {
        User user=current(auth);
        var profile=profiles.findByUser(user).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Profile not found"));
        var own=contributions.findByStudent(user);
        long submitted=own.size();
        long verified=own.stream().filter(c->c.getStatus()==ContributionStatus.VERIFIED).count();
        boolean unlocked=own.stream().anyMatch(c->c.getKind().name().equals("PREVIOUS") && c.getStatus()==ContributionStatus.VERIFIED);
        java.util.List<String> spocFor=spocService.activeSpocEvents(user);
        // only accepted contributions are counted
        Map<String,Long> byCategory=new java.util.LinkedHashMap<>();
        for (org.maatram.model.ContributionCategory c: org.maatram.model.ContributionCategory.values()) byCategory.put(c.name(),0L);
        for (var c: own) if (c.getStatus()==ContributionStatus.VERIFIED) byCategory.merge(c.getCategory().name(),1L,Long::sum);
        return Map.of("profile",profile,"submittedCount",submitted,"verifiedCount",verified,
                "currentContributionUnlocked",unlocked,"categoryCounts",byCategory,
                "isSpoc",!spocFor.isEmpty(),"spocFor",spocFor);
    }
}
