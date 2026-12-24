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
        Integer batchEnd=request.batchEnd();
        if (request.batchStart()!=null && batchEnd==null) batchEnd=batchEnd(request.batchStart(), request.degree(), Boolean.TRUE.equals(request.lateral()));
        checkBatch(request.batchStart(), batchEnd);
        StudentProfile profile=new StudentProfile();
        profile.setBatchStart(request.batchStart()); profile.setBatchEnd(batchEnd);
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

    /**
     * Only the joining year is asked: the final year follows from the course (B.E. 4 years, B.Sc 3, MBA 2, unknown 4),
     * one year less for lateral entry. The joining year must be recent (India time).
     */
    static int batchEnd(int start, String degree, boolean lateral) {
        int now=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).getYear();
        if (start<now-6 || start>now+1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Choose the year you joined college");
        int years=CourseCatalog.years(degree);
        return start+Math.max(1, lateral ? years-1 : years);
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

    private static String norm(String v) { return org.maatram.service.Names.key(v); }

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
        if (profile.getStatus()==ProfileStatus.REJECTED) return sendAgain(profile, request);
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

    /** The anchor sent the profile back: now everything can be corrected, and it waits for the anchor again. */
    private StudentProfile sendAgain(StudentProfile profile, ProfileRequest r) {
        Integer end=r.batchEnd();
        if (r.batchStart()!=null && end==null) end=batchEnd(r.batchStart(), r.degree(), Boolean.TRUE.equals(r.lateral()));
        checkBatch(r.batchStart(), end);
        profile.setName(r.name().trim()); profile.setCollege(r.college()); profile.setBranch(r.branch()); profile.setDegree(r.degree());
        if (r.batchStart()!=null) { profile.setBatchStart(r.batchStart()); profile.setBatchEnd(end); }
        String phone=cleanPhone(r.phone());
        if (phone!=null) profile.setPhone(phone);
        profile.setStatus(ProfileStatus.PENDING); profile.setRejectReason(null); profile.setVerifiedBy(null); profile.setVerifiedAt(null);
        StudentProfile saved=profiles.save(profile);
        notifier.anchorsOfCollege(saved.getCollege(),"PROFILE_WAITING",saved.getName()+" from "+saved.getCollege()+" corrected the profile and is waiting for verification.");
        return saved;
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
    private static void checkLink(String url) {
        if (url == null || url.isBlank()) return;
        try {
            URI uri = URI.create(url.trim());
            if (!uri.isAbsolute() || (!"http".equalsIgnoreCase(uri.getScheme()) && !"https".equalsIgnoreCase(uri.getScheme()))) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The photos link must start with https:// (for example a Google Drive link)");
        }
    }

    /** The college years a student can report work for: from the batch start to this year (or the last 4 years without a batch). */
    public java.util.List<Integer> collegeYears(User user) {
        int now = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).getYear();
        StudentProfile p = profiles.findByUser(user).orElse(null);
        int from = p != null && p.getBatchStart() != null ? p.getBatchStart() : now - 3;
        int to = p != null && p.getBatchEnd() != null ? Math.min(p.getBatchEnd(), now) : now;
        java.util.List<Integer> years = new java.util.ArrayList<>();
        for (int y = Math.max(from, now - 8); y <= to; y++) years.add(y);
        if (years.isEmpty()) years.add(now);
        return years;
    }

    private static ResponseStatusException bad(String m) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, m); }
    private static String clean(String v) { return v == null || v.isBlank() ? null : v.trim(); }
    private static String label(ContributionCategory c) {
        return switch (c) { case PHYSICAL_VERIFICATION -> "Physical verification"; case TELE_VERIFICATION -> "Tele-verification";
            case PALM_SEED -> "Palm seed plantation"; case SCHOOL_VISIT -> "School visit"; default -> "Other volunteering"; };
    }

    /** Checks one wizard card and puts its details on the contribution. */
    private void fill(Contribution c, WorkEntry e, java.util.List<Integer> years, java.time.LocalDate today, String where) {
        if (e.category() == null || e.category() == ContributionCategory.SPOC) throw bad(where + "choose what kind of work this was");
        boolean needsYear = e.category() != ContributionCategory.OTHER;
        if (needsYear && e.year() == null) throw bad(where + "choose the year");
        if (e.year() != null && !years.contains(e.year())) throw bad(where + "choose one of your college years");
        String place = clean(e.place()), link = clean(e.proofUrl());
        c.setCategory(e.category()); c.setKind(ContributionKind.PREVIOUS); c.setYear(e.year());
        c.setPlace(null); c.setCount(null); c.setPeriod(null); c.setDescription(null);
        java.time.LocalDate date = e.year() == null ? today : java.time.LocalDate.of(e.year(), 12, 31);
        c.setDate(date.isAfter(today) ? today : date);
        switch (e.category()) {
            case PHYSICAL_VERIFICATION -> {                 // one card per year: a year has many places, so only the count matters
                if (e.count() == null) throw bad(where + "enter how many verifications");
                c.setCount(e.count()); c.setTitle("Physical verification: " + e.count() + " verification" + (e.count() == 1 ? "" : "s") + " in " + e.year());
            }
            case TELE_VERIFICATION -> {
                if (e.count() == null) throw bad(where + "enter how many calls");
                c.setCount(e.count()); c.setPeriod(clean(e.period()));
                c.setTitle("Tele-verification: " + e.count() + " call" + (e.count() == 1 ? "" : "s") + " in " + e.year());
                link = null;                                                   // tele-verification has no proof
            }
            case PALM_SEED -> {
                if (place == null) throw bad(where + "enter the place");
                c.setPlace(place); c.setCount(e.count());
                c.setTitle("Palm seed plantation at " + place + (e.count() == null ? "" : " (" + e.count() + " seeds)"));
            }
            case SCHOOL_VISIT -> {
                if (place == null) throw bad(where + "enter the school name");
                c.setPlace(place); c.setTitle("School visit: " + place);
            }
            default -> {
                String title = clean(e.title());
                if (title == null) throw bad(where + "give it a title");
                c.setTitle(title); c.setDescription(clean(e.description()));
            }
        }
        if (link != null) { try { checkLink(link); } catch (ResponseStatusException x) { throw bad(where + "the link must start with https://"); } }
        c.setProofUrl(link);
    }

    /** The first-time contribution wizard: sent once, every card checked first, then all saved together. */
    @Transactional
    public java.util.List<Contribution> createBatch(User user, BatchRequest r) {
        if (contributions.findByStudent(user).stream().anyMatch(c -> c.getKind() == ContributionKind.PREVIOUS))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already sent your previous contributions. If your anchor returns one, fix it and send it again.");
        if (profiles.findByUser(user).isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT, "Finish your profile first, then add your contributions");
        if (r.entries().stream().anyMatch(java.util.Objects::isNull)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One of the cards is empty");
        java.util.List<Integer> years = collegeYears(user);
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        java.util.List<Contribution> ready = new java.util.ArrayList<>();
        int n = 0;
        for (WorkEntry e : r.entries()) {
            n++;
            Contribution c = new Contribution(); c.setStudent(user);
            fill(c, e, years, today, label(e.category() == null ? ContributionCategory.OTHER : e.category()) + ", card " + n + ": ");
            ready.add(c);
        }
        java.util.List<Contribution> out = contributions.saveAll(ready);
        StudentProfile p = profiles.findByUser(user).orElse(null);
        if (p != null) {
            String msg = p.getName() + " from " + p.getCollege() + " submitted " + out.size() + " contribution" + (out.size() == 1 ? "" : "s") + " for review.";
            notifier.zoneInchargesOfCollege(p.getCollege(), "CONTRIBUTION_WAITING", msg);
            notifier.anchorsOfCollege(p.getCollege(), "CONTRIBUTION_SUBMITTED", msg);
        }
        return out;
    }

    /** A previous contribution the anchor returned (rejected): the student fixes it and sends it again. */
    @Transactional
    public Contribution resubmit(User user, Long id, WorkEntry e) {
        Contribution c = contributions.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Contribution not found"));
        if (!c.getStudent().getId().equals(user.getId())) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Not your contribution");
        if (c.getStatus() != ContributionStatus.REJECTED || c.getKind() != ContributionKind.PREVIOUS)
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a returned contribution can be sent again");
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        fill(c, new WorkEntry(c.getCategory(), e.year(), e.place(), e.count(), e.period(), e.title(), e.description(), e.proofUrl()), collegeYears(user), today, "");
        c.setStatus(ContributionStatus.PENDING); c.setRejectReason(null); c.setVerifiedBy(null); c.setVerifiedAt(null); c.setVerificationComment(null);
        Contribution saved = contributions.save(c);
        profiles.findByUser(user).ifPresent(p -> notifier.anchorsOfCollege(p.getCollege(), "CONTRIBUTION_SUBMITTED", p.getName() + " fixed and sent again: " + saved.getTitle() + "."));
        return saved;
    }

    @Transactional
    public Contribution createOutside(User user, OutsideRequest r) {
        StudentProfile p = profiles.findByUser(user).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Profile not found"));
        if (p.getStatus() != ProfileStatus.VERIFIED) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Outside volunteering can be claimed once you are verified");
        java.time.LocalDate today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata"));
        if (r.date().isAfter(today)) throw bad("The date cannot be in the future");
        if (r.date().isBefore(today.minusYears(8))) throw bad("That date is too long ago");
        checkLink(r.proofUrl());
        Contribution c = new Contribution();
        ContributionCategory type = r.category() == null || r.category() == ContributionCategory.SPOC ? ContributionCategory.OTHER : r.category();
        c.setStudent(user); c.setKind(ContributionKind.OUTSIDE); c.setCategory(type);   // points follow the type of volunteering
        c.setPlace(r.organisation() == null || r.organisation().isBlank() ? null : r.organisation().trim()); c.setTitle(r.title().trim()); c.setDescription(clean(r.description()));
        c.setDate(r.date()); c.setYear(r.date().getYear()); c.setProofUrl(clean(r.proofUrl()));
        Contribution saved = contributions.save(c);
        notifier.zoneInchargesOfCollege(p.getCollege(), "CONTRIBUTION_WAITING", p.getName() + " from " + p.getCollege() + " claimed volunteering: " + saved.getTitle() + ".");
        return saved;
    }

    public Contribution createContribution(User user, ContributionRequest request) {
        ContributionKind kind=request.kind()==null ? ContributionKind.PREVIOUS : request.kind();
        if (kind==ContributionKind.CURRENT)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Volunteering with Maatram is counted automatically from attendance");
        if (kind==ContributionKind.OUTSIDE)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Use the Outside volunteering form for work with other organisations");
        if (kind==ContributionKind.PREVIOUS && contributions.findByStudent(user).stream().anyMatch(x -> x.getKind()==ContributionKind.PREVIOUS))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"You already sent your previous contributions");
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
        contribution.setDate(request.date()); contribution.setProofUrl(request.proofUrl());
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
