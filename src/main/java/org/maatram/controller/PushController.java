package org.maatram.controller;

import org.maatram.model.PushSubscription;
import org.maatram.model.User;
import org.maatram.repository.PushSubscriptionRepository;
import org.maatram.repository.UserRepository;
import org.maatram.service.PushKeyStore;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.Map;

/** Phone alerts (Web Push): the server key, and turning alerts on or off for this phone/browser. */
@RestController
@RequestMapping("/api/push")
@PreAuthorize("isAuthenticated()")
public class PushController {
    public record Keys(String p256dh, String auth) {}
    public record SubscribeRequest(String endpoint, Keys keys) {}
    public record UnsubscribeRequest(String endpoint) {}

    private final PushKeyStore keys;
    private final PushSubscriptionRepository subscriptions;
    private final UserRepository users;
    public PushController(PushKeyStore keys, PushSubscriptionRepository subscriptions, UserRepository users) {
        this.keys = keys; this.subscriptions = subscriptions; this.users = users;
    }
    private User me(Authentication a) { return users.findByEmail(a.getName()).orElseThrow(); }

    @GetMapping("/key")
    public Map<String, Object> key() { return Map.of("publicKey", keys.keys().publicKey()); }

    /** Saves this phone/browser for the signed-in person; the same endpoint moves to whoever signs in on it. */
    @PostMapping("/subscribe")
    @Transactional
    public Map<String, Object> subscribe(Authentication auth, @RequestBody SubscribeRequest r) {
        if (r == null || blank(r.endpoint()) || r.keys() == null || blank(r.keys().p256dh()) || blank(r.keys().auth()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing push subscription details");
        if (!r.endpoint().startsWith("https://") || r.endpoint().length() > 700)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not a valid push address");
        if (r.keys().p256dh().length() > 200 || r.keys().auth().length() > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Not valid push keys");
        PushSubscription s = subscriptions.findByEndpoint(r.endpoint()).orElseGet(PushSubscription::new);
        s.setEndpoint(r.endpoint()); s.setP256dh(r.keys().p256dh()); s.setAuth(r.keys().auth());
        s.setUserId(me(auth).getId()); s.setCreatedAt(Instant.now());
        subscriptions.save(s);
        return Map.of("subscribed", true);
    }

    @PostMapping("/unsubscribe")
    @Transactional
    public Map<String, Object> unsubscribe(Authentication auth, @RequestBody UnsubscribeRequest r) {
        if (r == null || blank(r.endpoint())) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing endpoint");
        Long me = me(auth).getId();
        subscriptions.findByEndpoint(r.endpoint()).filter(s -> s.getUserId().equals(me)).ifPresent(subscriptions::delete);
        return Map.of("subscribed", false);
    }

    private static boolean blank(String v) { return v == null || v.isBlank(); }
}
