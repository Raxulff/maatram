package org.maatram.service;

import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import org.apache.http.HttpResponse;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.maatram.model.PushSubscription;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.security.Security;

/** The real sender: signs with the VAPID keys and posts to the browser's push service (Google, Mozilla, Apple). */
@Component
public class WebPushSender implements PushSender {
    private static final int TTL_SECONDS = 24 * 60 * 60;
    private final PushKeyStore keys;
    private final String subject;
    private volatile nl.martijndwars.webpush.PushService client;

    public WebPushSender(PushKeyStore keys, @Value("${maatram.push.subject:mailto:noreply@maatram.org}") String subject) {
        this.keys = keys; this.subject = subject;
    }

    private nl.martijndwars.webpush.PushService client() throws Exception {
        if (client == null) synchronized (this) {
            if (client == null) {
                if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) Security.addProvider(new BouncyCastleProvider());
                PushKeyStore.Keys k = keys.keys();
                client = new nl.martijndwars.webpush.PushService(k.publicKey(), k.privateKey(), subject);
            }
        }
        return client;
    }

    @Override
    public int send(PushSubscription s, String payloadJson) throws Exception {
        nl.martijndwars.webpush.PushService c = client();     // also makes sure BouncyCastle is registered before keys are parsed
        Notification n = new Notification(s.getEndpoint(), s.getP256dh(), s.getAuth(), payloadJson.getBytes(StandardCharsets.UTF_8), TTL_SECONDS);
        HttpResponse r = c.send(n, Encoding.AES128GCM);
        return r.getStatusLine().getStatusCode();
    }
}
