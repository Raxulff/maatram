package org.maatram.service;

import org.maatram.dto.StudentDtos.*;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.List;
import java.net.URI;

@Service
public class StudentService {
    private final StudentProfileRepository profiles;
    private final ContributionRepository contributions;
    private final com.fasterxml.jackson.databind.ObjectMapper mapper;
    private final Notifier notifier;
    private final AuthService auth;
    private final UserRepository users;
    public StudentService(StudentProfileRepository profiles, ContributionRepository contributions, com.fasterxml.jackson.databind.ObjectMapper mapper, Notifier notifier, AuthService auth, UserRepository users) {
        this.profiles=profiles; this.contributions=contributions; this.mapper=mapper; this.notifier=notifier; this.auth=auth; this.users=users;
    }

    @Transactional
    public StudentProfile createProfile(User user, ProfileRequest request) {
        if (profiles.findByUser(user).isPresent())
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Onboarding is only allowed once");
        checkBatch(request.batchStart(), request.batchEnd());
        StudentProfile profile=new StudentProfile();
        profile.setBatchStart(request.batchStart()); profile.setBatchEnd(request.batchEnd());
        profile.setPhone(cleanPhone(request.phone()));
        profile.setUser(user); profile.setName(request.name()); profile.setCollege(request.college());
        profile.setBranch(request.branch()); profile.setDegree(request.degree()); profile.setYear(request.year()); profile.setVerificationMode(request.verificationMode());
        if (request.volunteeringType()!=null) {
            profile.setVolunteeringType(request.volunteeringType());
            profile.setVolunteeringDetails(VolunteeringValidator.clean(request.volunteeringType(), request.details(), mapper));
        }
        StudentProfile saved=profiles.save(profile);
        notifier.anchorsOfCollege(saved.getCollege(),"PROFILE_WAITING",saved.getName()+" from "+saved.getCollege()+" is waiting for verification.");
        return saved;
    }

    /** Batch is optional for old accounts, but if given it must look like 2024-2028. */
    private static void checkBatch(Integer start, Integer end) {
        if (start==null && end==null) return;
        if (start==null || end==null || start<1990 || end>2100 || end<=start || end-start>8)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter your batch as two years, for example 2024 to 2028");
    }

    /** Optional in the API (old accounts), but when given it must be a real phone number. */
    private static String cleanPhone(String v) {
        if (v==null || v.isBlank()) return null;
        String digits=v.replaceAll("[\\s-]","");
        if (!digits.matches("^\\+?[0-9]{10,13}$"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a valid phone number (10 digits)");
        return digits;
    }

    private static String norm(String v) { return v==null ? "" : v.trim().replaceAll("\\s+"," ").toLowerCase(); }

    public static final long EDIT_COOLDOWN_DAYS = 7;

    /** Contribution, email and phone share one edit allowance: once every 7 days. */
    private void requireEditAllowed(StudentProfile profile) {
        Instant last=profile.getLastEditedAt();
        if (last!=null && last.plus(EDIT_COOLDOWN_DAYS, java.time.temporal.ChronoUnit.DAYS).isAfter(Instant.now())) {
            java.time.LocalDate next=last.plus(EDIT_COOLDOWN_DAYS, java.time.temporal.ChronoUnit.DAYS).atZone(java.time.ZoneId.of("Asia/Kolkata")).toLocalDate();
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"You can edit your details once a week. Next edit: "+next+".");
        }
    }

    /**
     * Name, college, branch, degree and batch are set once at sign-up and can never be changed by the student.
     * Only the phone number can be edited here, and only once a week.
     */
    @Transactional
    public StudentProfile updateProfile(User user, ProfileRequest request) {
        StudentProfile profile=getProfile(user);
        boolean lockedChanged=!java.util.Objects.equals(profile.getName().trim(), request.name()==null?null:request.name().trim())
                || !norm(profile.getCollege()).equals(norm(request.college()))
                || !norm(profile.getBranch()).equals(norm(request.branch()))
                || !norm(profile.getDegree()).equals(norm(request.degree()))
                || (request.batchStart()!=null && !java.util.Objects.equals(profile.getBatchStart(), request.batchStart()))
                || (request.batchEnd()!=null && !java.util.Objects.equals(profile.getBatchEnd(), request.batchEnd()));
        if (lockedChanged)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Name, college, branch, degree and batch cannot be changed. Contact your college anchor.");
        String phone=cleanPhone(request.phone());
        if (phone==null || phone.equals(profile.getPhone())) return profile;      // nothing to change, no allowance used
        requireEditAllowed(profile);
        profile.setPhone(phone); profile.setLastEditedAt(Instant.now());
        return profiles.save(profile);
    }

    /** Changing the login email needs a code sent to the new address, and uses the weekly allowance. */
    @Transactional
    public String changeEmail(User user, String newEmail, String code) {
        String email=newEmail==null?"":newEmail.trim().toLowerCase();
        if (!email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Enter a valid email address");
        if (email.equals(user.getEmail())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"That is already your email");
        if (users.findByEmail(email).isPresent()) throw new ResponseStatusException(HttpStatus.CONFLICT,"That email is already used by another account");
        StudentProfile profile=profiles.findByUser(user).orElse(null);
        if (profile!=null) requireEditAllowed(profile);
        auth.verifyCode(email, code);
        user.setEmail(email); users.save(user);
        if (profile!=null) { profile.setLastEditedAt(Instant.now()); profiles.save(profile); }
        return auth.tokenFor(user);
    }

    public StudentProfile getProfile(User user) {
        return profiles.findByUser(user).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"Profile not found"));
    }

    @Transactional
    public Contribution createContribution(User user, ContributionRequest request) {
        ContributionKind kind=request.kind()==null ? ContributionKind.PREVIOUS : request.kind();
        if (request.date().isAfter(java.time.LocalDate.now().plusDays(1)))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"The date cannot be in the future");
        StudentProfile editing=profiles.findByUser(user).orElse(null);   // a student can add as many contributions as they have done
        if (kind==ContributionKind.CURRENT &&
            !contributions.existsByStudentAndKindAndStatus(user,ContributionKind.PREVIOUS,ContributionStatus.VERIFIED)) {
            throw new ResponseStatusException(HttpStatus.LOCKED,"Verify at least one previous contribution to unlock current contributions");
        }
        if (request.proofUrl()!=null && !request.proofUrl().isBlank()) {
            try {
                URI uri=URI.create(request.proofUrl());
                if (!uri.isAbsolute() || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme())))
                    throw new IllegalArgumentException();
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Proof URL must be a valid HTTP or HTTPS URL");
            }
        }
        Contribution contribution=new Contribution();
        contribution.setStudent(user); contribution.setTitle(request.title()); contribution.setDescription(request.description());
        contribution.setDate(request.date()); contribution.setHours(request.hours()); contribution.setProofUrl(request.proofUrl());
        contribution.setKind(kind);
        contribution.setCategory(request.category());
        Contribution saved=contributions.save(contribution);
        if (editing!=null) {
            String msg=editing.getName()+" from "+editing.getCollege()+" submitted a contribution: "+saved.getTitle()+".";
            notifier.zoneInchargesOfCollege(editing.getCollege(),"CONTRIBUTION_WAITING",msg);
            notifier.anchorsOfCollege(editing.getCollege(),"CONTRIBUTION_SUBMITTED",msg);
        }
        return saved;
    }

    public List<Contribution> getOwnContributions(User user) { return contributions.findByStudent(user); }
}
