package org.maatram.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
public class AuthDtos {
    public record OtpRequest(@Email @NotBlank String email) {}
    public record OtpVerify(@Email @NotBlank String email, @NotBlank String code) {}
    public record GoogleVerify(@NotBlank String idToken) {}
    public record PasswordLogin(@Email @NotBlank String email, @NotBlank String password, String portal) {}
    /** Used for both registration and password reset: the emailed code proves ownership of the address. */
    public record PasswordSet(@Email @NotBlank String email, @NotBlank String code,
                              @NotBlank @jakarta.validation.constraints.Size(min = 8, max = 72) String password) {}
    public record AuthResponse(String token, long expiresInSeconds, MeResponse user) {}
    public record MeResponse(long id, String email, String role, boolean hasProfile, String profileStatus, String college, String zone, String name) {}
}
