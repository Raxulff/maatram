package org.maatram.controller;

import jakarta.validation.Valid;
import org.maatram.dto.AuthDtos.*;
import org.maatram.service.AuthService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService auth;
    public AuthController(AuthService auth) { this.auth=auth; }

    @PostMapping("/otp/request")
    public ResponseEntity<Map<String,Object>> requestOtp(@Valid @RequestBody OtpRequest request) {
        return ResponseEntity.ok(auth.requestOtp(request.email()));
    }
    @PostMapping("/otp/verify")
    public ResponseEntity<AuthResponse> verifyOtp(@RequestHeader(value = "X-Own-Phone", required = false) String phone, @Valid @RequestBody OtpVerify request) {
        return ResponseEntity.ok(auth.keepOnPhone(auth.verifyOtp(request.email(),request.code()), phone != null));
    }
    @PostMapping("/google")
    public ResponseEntity<AuthResponse> verifyGoogle(@RequestHeader(value = "X-Own-Phone", required = false) String phone, @Valid @RequestBody GoogleVerify request) {
        return ResponseEntity.ok(auth.keepOnPhone(auth.verifyGoogle(request.idToken()), phone != null));
    }
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@RequestHeader(value = "X-Own-Phone", required = false) String phone, @Valid @RequestBody PasswordLogin request) {
        return ResponseEntity.ok(auth.keepOnPhone(auth.loginWithPassword(request.email(),request.password(),request.portal()), phone != null));
    }
    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@RequestHeader(value = "X-Own-Phone", required = false) String phone, @Valid @RequestBody PasswordSet request) {
        return ResponseEntity.ok(auth.keepOnPhone(auth.register(request.email(),request.code(),request.password()), phone != null));
    }
    @org.springframework.beans.factory.annotation.Autowired private org.maatram.service.DemoService demo;
    public record DemoRequest(String role) {}
    /** Try the demo as a student, anchor, zone in-charge or moderator. Nothing done in the demo is saved. */
    @PostMapping("/demo")
    public ResponseEntity<AuthResponse> demo(@RequestBody DemoRequest request) {
        return ResponseEntity.ok(demo.signIn(request.role()));
    }
    @PostMapping("/password/reset")
    public ResponseEntity<Map<String,Object>> reset(@Valid @RequestBody PasswordSet request) {
        auth.resetPassword(request.email(),request.code(),request.password());
        return ResponseEntity.ok(Map.of("reset",true));
    }
    @GetMapping("/config")
    public Map<String,Object> config() { return auth.publicConfig(); }
}
