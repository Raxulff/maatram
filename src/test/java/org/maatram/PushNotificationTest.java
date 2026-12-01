package org.maatram;

import org.junit.jupiter.api.Test;
import org.maatram.model.*;
import org.maatram.repository.*;
import org.maatram.security.JwtService;
import org.maatram.service.PushKeyStore;
import org.maatram.service.PushSender;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.security.Security;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Phone alerts: key, subscribe/unsubscribe, and every saved notification reaching the sender. */
@SpringBootTest(properties = "maatram.push.enabled=true")
@AutoConfigureMockMvc
class PushNotificationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired NotificationRepository notifications;
    @Autowired PushSubscriptionRepository subscriptions;
    @Autowired PushKeyStore keyStore;
    @Autowired JwtService jwt;
    @MockBean PushSender sender;

    private MockHttpServletRequestBuilder as(MockHttpServletRequestBuilder b, User u) {
        return b.header("Authorization", "Bearer " + jwt.createToken(u.getId(), u.getEmail()));
    }
    private User user(Role r) { User u = new User(UUID.randomUUID() + "@t.local"); u.setRole(r); return users.save(u); }
    private static String sub(String endpoint) {
        return "{\"endpoint\":\"" + endpoint + "\",\"expirationTime\":null,\"keys\":{\"p256dh\":\"BPk-test-key\",\"auth\":\"auth-secret\"}}";
    }

    @Test
    void keyIsMadeOnceAndWorksWithTheWebPushLibrary() throws Exception {
        User s = user(Role.STUDENT);
        mvc.perform(get("/api/push/key")).andExpect(status().is4xxClientError());
        String body = mvc.perform(as(get("/api/push/key"), s)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String key = keyStore.keys().publicKey();
        assertTrue(body.contains(key));
        assertEquals(87, key.length());                                   // 65-byte uncompressed P-256 point, base64url
        assertEquals(key, keyStore.keys().publicKey());                    // the same key every time

        if (Security.getProvider("BC") == null) Security.addProvider(new org.bouncycastle.jce.provider.BouncyCastleProvider());
        var client = new nl.martijndwars.webpush.PushService(key, keyStore.keys().privateKey(), "mailto:test@example.org");
        assertTrue(nl.martijndwars.webpush.Utils.verifyKeyPair(client.getPrivateKey(), client.getPublicKey()));

        // a browser-like subscription (its own P-256 key + 16-byte auth secret) encrypts and signs without errors
        var browser = PushKeyStore.class.getDeclaredMethod("generate"); browser.setAccessible(true);
        String p256dh = ((PushKeyStore.Keys) browser.invoke(null)).publicKey();
        String auth = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[16]);
        var n = new nl.martijndwars.webpush.Notification("https://fcm.googleapis.com/fcm/send/abc", p256dh, auth,
                "{\"title\":\"Maatram\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8), 60);
        var post = client.preparePost(n, nl.martijndwars.webpush.Encoding.AES128GCM);
        assertTrue(post.getFirstHeader("Authorization").getValue().startsWith("vapid t="));
    }

    @Test
    void subscribeMovesToTheSignedInPersonAndOnlyTheOwnerCanUnsubscribe() throws Exception {
        User a = user(Role.STUDENT), b = user(Role.STUDENT);
        String ep = "https://push.example.org/" + UUID.randomUUID();
        mvc.perform(as(post("/api/push/subscribe").contentType(MediaType.APPLICATION_JSON).content(sub(ep)), a)).andExpect(status().isOk());
        assertEquals(a.getId(), subscriptions.findByEndpoint(ep).orElseThrow().getUserId());
        mvc.perform(as(post("/api/push/subscribe").contentType(MediaType.APPLICATION_JSON).content(sub(ep)), b)).andExpect(status().isOk());
        assertEquals(b.getId(), subscriptions.findByEndpoint(ep).orElseThrow().getUserId());
        assertEquals(1, subscriptions.findAll().stream().filter(x -> x.getEndpoint().equals(ep)).count());

        mvc.perform(as(post("/api/push/subscribe").contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"http://x\"}"), a)).andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/push/unsubscribe").contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + ep + "\"}"), a)).andExpect(status().isOk());
        assertTrue(subscriptions.findByEndpoint(ep).isPresent());          // a is not the owner any more
        mvc.perform(as(post("/api/push/unsubscribe").contentType(MediaType.APPLICATION_JSON).content("{\"endpoint\":\"" + ep + "\"}"), b)).andExpect(status().isOk());
        assertTrue(subscriptions.findByEndpoint(ep).isEmpty());
    }

    @Test
    void everySavedNotificationIsPushedAndGoneSubscriptionsAreDropped() throws Exception {
        User s = user(Role.STUDENT), other = user(Role.STUDENT);
        String ep = "https://push.example.org/" + UUID.randomUUID();
        mvc.perform(as(post("/api/push/subscribe").contentType(MediaType.APPLICATION_JSON).content(sub(ep)), s)).andExpect(status().isOk());
        when(sender.send(any(), anyString())).thenReturn(201);

        notifications.save(new Notification(s.getId(), "SELECTED", 42L, "You got a seat"));
        verify(sender, timeout(5000)).send(argThat(x -> x.getEndpoint().equals(ep)),
                argThat(p -> p.contains("\"title\":\"Maatram\"") && p.contains("You got a seat") && p.contains("/#/events/42")));

        notifications.save(new Notification(other.getId(), "SELECTED", null, "Not for s"));   // nobody subscribed: nothing sent
        verify(sender, after(300).never()).send(any(), contains("Not for s"));

        when(sender.send(any(), anyString())).thenReturn(410);
        notifications.save(new Notification(s.getId(), "ANNOUNCEMENT", null, "Hello"));
        verify(sender, timeout(5000)).send(any(), argThat(p -> p.contains("Hello") && p.contains("\"url\":\"/\"")));
        for (int i = 0; i < 50 && subscriptions.findByEndpoint(ep).isPresent(); i++) Thread.sleep(100);
        assertTrue(subscriptions.findByEndpoint(ep).isEmpty());

        doThrow(new RuntimeException("network down")).when(sender).send(any(), anyString());
        mvc.perform(as(post("/api/push/subscribe").contentType(MediaType.APPLICATION_JSON).content(sub(ep)), s)).andExpect(status().isOk());
        assertDoesNotThrow(() -> notifications.save(new Notification(s.getId(), "DAY_BEFORE", 1L, "Tomorrow")));
    }
}
