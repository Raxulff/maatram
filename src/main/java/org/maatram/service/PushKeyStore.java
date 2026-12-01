package org.maatram.service;

import org.maatram.model.PushKeys;
import org.maatram.repository.PushKeysRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

/**
 * The VAPID key pair that signs phone alerts. Made once on first use and kept in the push_keys table,
 * so nobody has to set anything up. VAPID_PUBLIC_KEY / VAPID_PRIVATE_KEY override it when both are set.
 */
@Component
public class PushKeyStore {
    public record Keys(String publicKey, String privateKey) {}

    private final PushKeysRepository repo;
    private final String envPublic, envPrivate;
    private volatile Keys cached;

    public PushKeyStore(PushKeysRepository repo,
                        @Value("${maatram.push.public-key:}") String envPublic,
                        @Value("${maatram.push.private-key:}") String envPrivate) {
        this.repo = repo;
        this.envPublic = envPublic == null ? "" : envPublic.trim();
        this.envPrivate = envPrivate == null ? "" : envPrivate.trim();
    }

    public Keys keys() {
        Keys k = cached;
        if (k != null) return k;
        synchronized (this) {
            if (cached != null) return cached;
            if (!envPublic.isEmpty() && !envPrivate.isEmpty()) cached = new Keys(envPublic, envPrivate);
            else cached = repo.findFirstByOrderByIdAsc().map(p -> new Keys(p.getPublicKey(), p.getPrivateKey()))
                    .orElseGet(() -> { Keys made = generate(); repo.save(new PushKeys(made.publicKey(), made.privateKey())); return made; });
            return cached;
        }
    }

    /** A fresh P-256 pair: public = uncompressed point (65 bytes), private = the 32-byte secret, both base64url without padding. */
    static Keys generate() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair kp = g.generateKeyPair();
            ECPublicKey pub = (ECPublicKey) kp.getPublic();
            ECPrivateKey priv = (ECPrivateKey) kp.getPrivate();
            byte[] point = new byte[65];
            point[0] = 4;
            System.arraycopy(fixed(pub.getW().getAffineX()), 0, point, 1, 32);
            System.arraycopy(fixed(pub.getW().getAffineY()), 0, point, 33, 32);
            Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
            return new Keys(b64.encodeToString(point), b64.encodeToString(fixed(priv.getS())));
        } catch (Exception e) {
            throw new IllegalStateException("Could not make the phone-alert keys", e);
        }
    }

    private static byte[] fixed(BigInteger v) {
        byte[] raw = v.toByteArray(), out = new byte[32];
        int n = Math.min(raw.length, 32);
        System.arraycopy(raw, raw.length - n, out, 32 - n, n);
        return out;
    }
}
