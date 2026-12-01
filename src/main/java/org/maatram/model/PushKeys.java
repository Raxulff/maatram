package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

/** The server's own VAPID key pair for phone alerts, made once on first start (base64url, no padding). */
@Entity
@Table(name = "push_keys")
public class PushKeys {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 200) private String publicKey;
    @Column(nullable = false, length = 200) private String privateKey;
    @Column(nullable = false) private Instant createdAt = Instant.now();

    public PushKeys() {}
    public PushKeys(String publicKey, String privateKey) { this.publicKey = publicKey; this.privateKey = privateKey; }
    public Long getId() { return id; }
    public String getPublicKey() { return publicKey; }
    public String getPrivateKey() { return privateKey; }
    public Instant getCreatedAt() { return createdAt; }
}
