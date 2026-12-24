package org.maatram.controller;

import org.maatram.dto.AuthDtos.*;
import org.maatram.model.User;
import org.maatram.repository.StudentProfileRepository;
import org.maatram.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class UserController {
    private final UserRepository users;
    private final StudentProfileRepository profiles;
    private final org.maatram.service.AuthService auth;
    private final org.maatram.repository.EventRepository events;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.CollegeRepository collegeRepo;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.ContributionRepository contributionRepo;
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.repository.AuditLogRepository auditRepo;
    public UserController(UserRepository users, StudentProfileRepository profiles, org.maatram.service.AuthService auth, org.maatram.repository.EventRepository events) { this.users=users; this.profiles=profiles; this.auth=auth; this.events=events; }

    public record PasswordChange(String current, String password) {}
    public record OfficialProfile(String name, String college, String degree, String course, String jobTitle, String company) {}

    /** The official's own profile. Nothing is returned until they have saved it from Settings. */
    @GetMapping("/me/official-profile")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public java.util.Map<String,Object> officialProfile(Authentication authentication) {
        return officialView(users.findByEmail(authentication.getName()).orElseThrow());
    }

    @PutMapping("/me/official-profile")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public java.util.Map<String,Object> saveOfficialProfile(Authentication authentication, @RequestBody OfficialProfile r) {
        User u=users.findByEmail(authentication.getName()).orElseThrow();
        u.setOfficialName(clean(r.name(),"Name")); u.setStudiedCollege(clean(r.college(),"College"));
        u.setOfficialDegree(clean(r.degree(),"Degree")); u.setOfficialCourse(clean(r.course(),"Course"));
        u.setJobTitle(optional(r.jobTitle(),"Job role")); u.setCompany(optional(r.company(),"Company"));
        users.save(u);
        return officialView(u);
    }

    /** Optional field: blank means "not set" and is stored as null so it is never shown. */
    @DeleteMapping("/me/official-profile")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public java.util.Map<String,Object> clearOfficialProfile(Authentication authentication) {
        User u=users.findByEmail(authentication.getName()).orElseThrow();
        u.setOfficialName(null); u.setStudiedCollege(null); u.setOfficialDegree(null); u.setOfficialCourse(null); u.setJobTitle(null); u.setCompany(null);
        users.save(u);
        return officialView(u);
    }

    private static String optional(String v, String label) {
        String s=v==null?"":v.trim();
        if (s.isEmpty()) return null;
        if (s.length()>150) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,label+" is too long");
        return s;
    }

    private static String clean(String v, String label) {
        String s=v==null?"":v.trim();
        if (s.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,label+" is required");
        if (s.length()>150) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,label+" is too long");
        return s;
    }

    private java.util.Map<String,Object> officialView(User u) {
        java.util.Map<String,Object> m=new java.util.LinkedHashMap<>();
        boolean saved=u.getOfficialName()!=null;
        m.put("saved",saved);
        if (!saved) return m;
        m.put("name",u.getOfficialName()); m.put("college",u.getStudiedCollege()); m.put("degree",u.getOfficialDegree());
        m.put("course",u.getOfficialCourse());
        if (u.getJobTitle()!=null) m.put("jobTitle",u.getJobTitle());
        if (u.getCompany()!=null) m.put("company",u.getCompany());
        m.put("eventsOrganised",events.countByCreatedBy(u.getId()));
        m.put("email",u.getEmail()); m.put("memberSince",u.getCreatedAt());
        // a short summary of the whole workspace, and what this person did most recently
        java.util.Map<String,Object> glance=new java.util.LinkedHashMap<>();
        var students=profiles.findAll().stream().filter(p -> !org.maatram.service.Who.hidden(p.getUser())).toList();
        glance.put("students",students.size()); glance.put("samples",students.stream().filter(p -> org.maatram.service.Who.sample(p.getUser())).count());
        glance.put("waiting",students.stream().filter(p -> p.getStatus()==org.maatram.model.ProfileStatus.PENDING).count());
        glance.put("colleges",collegeRepo.count());
        glance.put("officials",users.officials().size());
        glance.put("events",events.real().size());
        glance.put("acceptedContributions",contributionRepo.findByStatus(org.maatram.model.ContributionStatus.VERIFIED).size());
        m.put("glance",glance);
        return m;
    }

    @PostMapping("/me/password")
    @PreAuthorize("isAuthenticated()")
    public java.util.Map<String,Object> changePassword(Authentication authentication, @RequestBody PasswordChange r) {
        User user=users.findByEmail(authentication.getName()).orElseThrow();
        auth.changePassword(user,r.current(),r.password());
        return java.util.Map.of("changed",true);
    }

    public record ContactRequest(String name, String phone) {}
    /** Anchors and zone in-charges: the name and phone number their students see. */
    @PutMapping("/me/contact")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public java.util.Map<String,Object> saveContact(Authentication authentication, @RequestBody ContactRequest r) {
        User u=users.findByEmail(authentication.getName()).orElseThrow();
        String phone=r.phone()==null?"":r.phone().replaceAll("[\\s-]","");
        if (!phone.isEmpty() && !phone.matches("\\+?[0-9]{10,13}")) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Enter a valid 10-digit phone number");
        u.setOfficialName(optional(r.name(),"Name")); u.setOfficialPhone(phone.isEmpty()?null:phone);
        users.save(u);
        return java.util.Map.of("name",u.getOfficialName()==null?"":u.getOfficialName(),"phone",u.getOfficialPhone()==null?"":u.getOfficialPhone());
    }
    @GetMapping("/me/contact")
    @PreAuthorize("hasAnyRole('MODERATOR','ANCHOR','ZONE_INCHARGE','SITE_INCHARGE')")
    public java.util.Map<String,Object> contact(Authentication authentication) {
        User u=users.findByEmail(authentication.getName()).orElseThrow();
        return java.util.Map.of("name",u.getOfficialName()==null?"":u.getOfficialName(),"phone",u.getOfficialPhone()==null?"":u.getOfficialPhone());
    }

    public record DeleteRequest(String confirm) {}
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.AccountService accounts;
    /** Anyone except the office can delete their own account (type DELETE to confirm). */
    @PostMapping("/me/delete")
    @PreAuthorize("isAuthenticated()")
    public java.util.Map<String,Object> deleteAccount(Authentication authentication, @RequestBody DeleteRequest r) {
        if (r==null || !"DELETE".equals(r.confirm())) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Type DELETE to confirm");
        accounts.delete(users.findByEmail(authentication.getName()).orElseThrow());
        return java.util.Map.of("deleted",true);
    }

    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    public MeResponse me(Authentication authentication) {
        User user=users.findByEmail(authentication.getName()).orElseThrow();
        var profile=profiles.findByUser(user);
        return new MeResponse(user.getId(),user.getEmail(),user.getRole().name(),
                profile.isPresent(),profile.map(p -> p.getStatus().name()).orElse(null),user.getCollege(),user.getZone(),
                profile.map(p -> p.getName()).orElse(user.getOfficialName()));
    }
}
