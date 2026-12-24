package org.maatram.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {
    private final Algorithm algorithm;
    public JwtService(@Value("${maatram.jwt-secret}") String secret) {
        algorithm = Algorithm.HMAC256(secret);
    }
    /** Officials and shared computers sign in again every day. */
    public static final java.time.Duration NORMAL = java.time.Duration.ofHours(8);
    /** A student's own phone stays signed in, so the QR at the venue works at once. */
    public static final java.time.Duration OWN_PHONE = java.time.Duration.ofDays(30);
    public String createToken(Long userId, String email) { return createToken(userId, email, NORMAL); }
    public String createToken(Long userId, String email, java.time.Duration valid) {
        Instant now = Instant.now();
        return JWT.create()
                .withSubject(email)
                .withClaim("uid", userId)
                .withIssuedAt(Date.from(now))
                .withExpiresAt(Date.from(now.plus(valid)))
                .sign(algorithm);
    }
    public DecodedJWT verify(String token) {
        return JWT.require(algorithm).build().verify(token);
    }
}
