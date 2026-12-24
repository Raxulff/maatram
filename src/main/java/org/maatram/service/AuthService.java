package org.maatram.service;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.maatram.dto.AuthDtos.*;
import org.maatram.model.User;
import org.maatram.repository.StudentProfileRepository;
import org.maatram.repository.UserRepository;
import org.maatram.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class AuthService {
    private static final class Otp {
        final String code; final Instant expiresAt; int attempts;
        Otp(String code, Instant expiresAt) { this.code=code; this.expiresAt=expiresAt; }
    }
    private record Lock(int failures, Instant until) {}
    private static final int MAX_ATTEMPTS = 5;
    private final Map<String, Lock> loginFailures = new ConcurrentHashMap<>();
    private final org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder =
            new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder();
    private final Map<String, Otp> otps = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final UserRepository users;
    private final StudentProfileRepository profiles;
    private final JwtService jwt;
    private final String googleClientId;
    private final boolean otpDevEcho;
    private final MailService mail;
    private final long otpMinInterval;
    private final Map<String, Instant> lastOtpRequest = new ConcurrentHashMap<>();

    public AuthService(UserRepository users, StudentProfileRepository profiles, JwtService jwt,
                       @Value("${maatram.google-client-id:}") String googleClientId,
                       @Value("${maatram.otp-dev-echo:false}") boolean otpDevEcho, MailService mail,
                       @Value("${maatram.otp-min-interval-seconds:30}") long otpMinInterval) {
        this.mail=mail; this.otpMinInterval=otpMinInterval;
        this.users=users; this.profiles=profiles; this.jwt=jwt;
        this.googleClientId=googleClientId; this.otpDevEcho=otpDevEcho;
    }

    public Map<String,Object> requestOtp(String email) {
        String normalized=email.trim().toLowerCase();
        Instant last=lastOtpRequest.get(normalized);
        if (last != null && last.plusSeconds(otpMinInterval).isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Please wait 30 seconds before requesting another code");
        String code=String.format("%06d", random.nextInt(1_000_000));
        Map<String,Object> response=new java.util.HashMap<>();
        response.put("expiresInSeconds",300);
        if (mail.isConfigured()) {
            try {
                mail.send(normalized,"Your Maatram verification code",
                        "Your Maatram verification code is " + code + ".\nIt expires in 5 minutes. If you did not request it, ignore this email.");
            } catch (Exception e) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Could not send the email. Please try again shortly.",e);
            }
            response.put("emailed",true);
        } else if (otpDevEcho) {
            response.put("devOtp",code); // no mail server configured: dev convenience only
        } else {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Email delivery is not configured on the server yet.");
        }
        otps.put(normalized,new Otp(code,Instant.now().plusSeconds(300)));
        lastOtpRequest.put(normalized,Instant.now());
        return response;
    }

    /** Validates and consumes a one-time code. Five wrong guesses burn the code. */
    private void consumeOtp(String normalized, String code) {
        Otp otp=otps.get(normalized);
        if (otp == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Request a code first");
        if (otp.expiresAt.isBefore(Instant.now())) {
            otps.remove(normalized);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Code expired");
        }
        if (code == null || !otp.code.equals(code.trim())) {
            if (++otp.attempts >= MAX_ATTEMPTS) otps.remove(normalized);
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid code");
        }
        otps.remove(normalized); // single-use
    }

    /** Google and emailed-code sign-in are for students only. Officials always use email and password. */
    private void studentsOnly(String email) {
        users.findByEmail(email).ifPresent(u -> {
            if (u.getRole()!=org.maatram.model.Role.STUDENT || u.getStaffStatus()!=null)
                throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Officials sign in with their email and password on the Administration page.");
        });
    }

    public AuthResponse verifyOtp(String email, String code) {
        String normalized=email.trim().toLowerCase();
        studentsOnly(normalized);
        consumeOtp(normalized,code);
        return login(normalized);
    }

    public AuthResponse register(String email, String code, String password) {
        String normalized=email.trim().toLowerCase();
        var existing=users.findByEmail(normalized);
        if (existing.isPresent() && existing.get().getPasswordHash()!=null)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Account already exists. Sign in or use Forgot password.");
        consumeOtp(normalized,code);
        User user=existing.orElseGet(() -> new User(normalized));
        user.setPasswordHash(encoder.encode(password));
        users.save(user);
        return login(normalized);
    }

    /** Used when a signed-in student proves they own a new email address. */
    public void verifyCode(String email, String code) {
        try { consumeOtp(email.trim().toLowerCase(), code); }
        catch (ResponseStatusException wrong) {        // 401 means "your sign-in is over": a wrong code is not that
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid code".equals(wrong.getReason()) ? "This code is not right. Look at the email again." : wrong.getReason());
        }
    }

    public String tokenFor(User user) { return jwt.createToken(user.getId(), user.getEmail()); }

    public String hash(String password) { return encoder.encode(password); }

    public void changePassword(User user, String current, String password) {
        if (user.getPasswordHash()==null || current==null || !encoder.matches(current,user.getPasswordHash()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Current password is incorrect");
        if (password==null || password.length()<8 || password.length()>72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"New password must be 8 to 72 characters");
        user.setPasswordHash(encoder.encode(password));
        users.save(user);
    }

    public void resetPassword(String email, String code, String password) {
        String normalized=email.trim().toLowerCase();
        User user=users.findByEmail(normalized).orElse(null);
        consumeOtp(normalized,code);
        if (user == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"No account for this email");
        user.setPasswordHash(encoder.encode(password));
        user.setSignInsFrom(Instant.now());
        users.save(user);
        loginFailures.remove(normalized);
    }

    /** A student on their own phone stays signed in for 30 days. Officials, the demo and computers keep the normal 8 hours. */
    public AuthResponse keepOnPhone(AuthResponse r, boolean ownPhone) {
        if (!ownPhone || !"STUDENT".equals(r.user().role()) || DemoService.isDemo(r.user().email())) return r;
        return new AuthResponse(jwt.createToken(r.user().id(), r.user().email(), JwtService.OWN_PHONE), JwtService.OWN_PHONE.toSeconds(), r.user());
    }

    /** portal: STUDENT or ADMIN. Each login page only admits its own kind of account. */
    public AuthResponse loginWithPassword(String email, String password, String portal) {
        String normalized=email.trim().toLowerCase();
        Lock lock=loginFailures.get(normalized);
        if (lock != null && lock.until() != null && lock.until().isAfter(Instant.now()))
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Too many failed attempts. Try again in a few minutes.");
        User user=users.findByEmail(normalized).orElse(null);
        boolean ok=user!=null && user.getPasswordHash()!=null && encoder.matches(password,user.getPasswordHash());
        if (!ok) {
            int f=(lock==null?0:lock.failures())+1;
            loginFailures.put(normalized,new Lock(f,f>=MAX_ATTEMPTS?Instant.now().plusSeconds(15*60):null));
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid email or password");
        }
        loginFailures.remove(normalized);
        if ("PENDING".equals(user.getStaffStatus()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This official account is not active. Contact the Office.");
        if ("REJECTED".equals(user.getStaffStatus()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This official account is disabled. Contact the Office.");
        boolean office=user.getRole()!=org.maatram.model.Role.STUDENT;
        if ("ADMIN".equalsIgnoreCase(portal) && !office)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This is a student account. Use the Student Planner sign-in.");
        if ("STUDENT".equalsIgnoreCase(portal) && office)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This is an official account. Use the Administration sign-in.");
        return login(normalized);
    }

    public Map<String,Object> publicConfig() {
        Map<String,Object> m=new java.util.HashMap<>();
        m.put("googleClientId",googleClientId==null?"":googleClientId);
        return m;
    }

    public AuthResponse verifyGoogle(String idToken) {
        if (googleClientId == null || googleClientId.isBlank())
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Google sign-in is not configured");
        GoogleIdTokenVerifier verifier=new GoogleIdTokenVerifier.Builder(new NetHttpTransport(),GsonFactory.getDefaultInstance())
                .setAudience(Collections.singletonList(googleClientId)).build();
        try {
            GoogleIdToken token=verifier.verify(idToken);
            if (token == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid Google token");
            GoogleIdToken.Payload payload=token.getPayload();
            Boolean verified=payload.getEmailVerified();
            if (verified == null || !verified) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Google email is not verified");
            String googleEmail=payload.getEmail().trim().toLowerCase();
            studentsOnly(googleEmail);
            return login(googleEmail);
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid Google token",e); }
    }

    /** Sign-in for the read-only demo accounts (see DemoService). */
    public AuthResponse demoResponse(User user) {
        var profile=profiles.findByUser(user);
        MeResponse me=new MeResponse(user.getId(),user.getEmail(),user.getRole().name(),
                profile.isPresent(),profile.map(p -> p.getStatus().name()).orElse(null),user.getCollege(),user.getZone(),
                profile.map(p -> p.getName()).orElse(user.getOfficialName()));
        return new AuthResponse(jwt.createToken(user.getId(),user.getEmail()),2*60*60,me);
    }

    /** Somebody who tries a practice run on their own phone, without an account (see PracticeService). */
    public AuthResponse guestResponse(User user, String name) {
        return new AuthResponse(jwt.createToken(user.getId(),user.getEmail(),java.time.Duration.ofHours(4)),4*60*60,
                new MeResponse(user.getId(),user.getEmail(),user.getRole().name(),true,"VERIFIED",null,null,name));
    }

    private AuthResponse login(String email) {
        User user=users.findByEmail(email).orElseGet(() -> users.save(new User(email)));
        if ("PENDING".equals(user.getStaffStatus()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This official account is not active. Contact the Office.");
        if ("REJECTED".equals(user.getStaffStatus()))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"This official account is disabled. Contact the Office.");
        var profile=profiles.findByUser(user);
        MeResponse me=new MeResponse(user.getId(),user.getEmail(),user.getRole().name(),
                profile.isPresent(),profile.map(p -> p.getStatus().name()).orElse(null),user.getCollege(),user.getZone(),
                profile.map(p -> p.getName()).orElse(user.getOfficialName()));
        return new AuthResponse(jwt.createToken(user.getId(),user.getEmail()),8*60*60,me);
    }
}
