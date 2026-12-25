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
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CollegeIndex collegeIndex;
    public StudentController(UserRepository users, StudentService service, ContributionRepository contributions,
                             StudentProfileRepository profiles) {
        this.users=users; this.service=service; this.contributions=contributions; this.profiles=profiles;
    }
    private User current(Authentication auth) { return users.findByEmail(auth.getName()).orElseThrow(); }

    @PostMapping("/profile")
    public StudentProfile createProfile(Authentication auth, @Valid @RequestBody ProfileRequest request) {
        return service.createProfile(current(auth),request);
    }
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.CreditService credits;
    /** How many credits I have, where they came from, and whether the others go first at the next volunteering. */
    @GetMapping("/credits")
    public Map<String,Object> credits(Authentication auth) { return credits.book(current(auth)); }
    /** Anchor, zone in-charge and zone for the student's college: nothing to type, it follows the college. */
    @GetMapping("/contacts")
    public Map<String,Object> contacts(Authentication authentication) {
        User me=users.findByEmail(authentication.getName()).orElseThrow();
        var profile=profiles.findByUser(me).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Profile not found"));
        String want=norm(profile.getCollege());
        Map<String,Object> out=new java.util.LinkedHashMap<>();
        String zone=collegeIndex.zoneOf(profile.getCollege());
        out.put("zone",zone);
        out.put("memberSince",me.getCreatedAt());
        out.put("verifiedOn",profile.getVerifiedAt());
        out.put("anchor",users.officials().stream().filter(u->u.getRole()==org.maatram.model.Role.ANCHOR && u.getStaffStatus()==null && !org.maatram.service.DemoService.isDemo(u.getEmail()) && norm(u.getCollege()).equals(want))
                .map(this::label).findFirst().orElse(null));
        out.put("zoneIncharge",zone==null?null:users.officials().stream().filter(u->u.getRole()==org.maatram.model.Role.ZONE_INCHARGE && u.getStaffStatus()==null && !org.maatram.service.DemoService.isDemo(u.getEmail()) && norm(u.getZone()).equals(norm(zone)))
                .map(this::label).findFirst().orElse(null));
        return out;
    }
    private Map<String,Object> label(User u) {
        Map<String,Object> m=new java.util.LinkedHashMap<>();
        m.put("name",u.getOfficialName()); m.put("phone",u.getOfficialPhone()); m.put("email",u.getEmail());
        return m;
    }
    private static String norm(String v) { return org.maatram.service.Names.key(v); }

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
        String want=org.maatram.service.Names.key(profile.getCollege());
        for (User u: users.officials()) if (u.getRole()==org.maatram.model.Role.ANCHOR && u.getStaffStatus()==null && !org.maatram.service.DemoService.isDemo(u.getEmail()) && u.getCollege()!=null
                && org.maatram.service.Names.key(u.getCollege()).equals(want))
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
    /** Volunteering outside Maatram (another NGO, a camp...), for verified students. */
    @PostMapping("/contributions/outside")
    public Contribution claimOutside(Authentication auth, @Valid @RequestBody OutsideRequest request) {
        return service.createOutside(current(auth), request);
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
        // sent work is checked as it was sent; if the anchor returns it, the student fixes it with "resubmit"
        throw new ResponseStatusException(HttpStatus.CONFLICT,"Sent contributions cannot be edited. If your anchor returns one, fix it and send it again.");
    }
    /** Submitted contributions are never removed by the student: the anchor checks them, and returns them if something is wrong. */
    @DeleteMapping("/contributions/{id}")
    public Map<String,Object> deleteContribution(Authentication auth, @PathVariable Long id) {
        throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Submitted contributions cannot be removed. If your anchor returns one, fix it and send it again.");
    }
    /** Fix a returned contribution and send it again. */
    @PutMapping("/contributions/{id}/resubmit")
    public Contribution resubmit(Authentication auth, @PathVariable Long id, @Valid @RequestBody WorkEntry entry) {
        return service.resubmit(current(auth), id, entry);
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
        Map<String,Long> work=new java.util.HashMap<>();          // how many verifications, visits... were actually done
        for (var c: own) if (c.getStatus()==ContributionStatus.VERIFIED) { byCategory.merge(c.getCategory().name(),1L,Long::sum);
            work.merge(c.getCategory().name(),(long)(c.getCount()==null||c.getCount()<1?1:c.getCount()),Long::sum); }
        return Map.of("profile",profile,"submittedCount",submitted,"verifiedCount",verified,
                "currentContributionUnlocked",unlocked,"categoryCounts",byCategory,"categoryWork",work,
                "isSpoc",!spocFor.isEmpty(),"spocFor",spocFor);
    }
}
