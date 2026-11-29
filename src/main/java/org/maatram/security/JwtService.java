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
    public String createToken(Long userId, String email) {
        Instant now = Instant.now();
        return JWT.create()
                .withSubject(email)
                .withClaim("uid", userId)
                .withIssuedAt(Date.from(now))
                .withExpiresAt(Date.from(now.plusSeconds(8 * 60 * 60)))
                .sign(algorithm);
    }
    public DecodedJWT verify(String token) {
        return JWT.require(algorithm).build().verify(token);
    }
}
