package org.maatram.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Render's free server sleeps after 15 quiet minutes and then needs a minute or more to wake up. While it is up in the
 * daytime (7 am to 11 pm IST) it visits its own address every 10 minutes, so it stays awake. Nights are left out on
 * purpose: about 500 of the 750 free hours a month are used. RENDER_EXTERNAL_URL is set by Render; anywhere else this does nothing.
 */
@Component
public class KeepAwake {
    private final String url; private final boolean enabled;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    public KeepAwake(@Value("${RENDER_EXTERNAL_URL:}") String url, @Value("${KEEP_AWAKE:true}") boolean enabled) { this.url = url; this.enabled = enabled; }

    static boolean daytime(ZonedDateTime now) { int h = now.withZoneSameInstant(ZoneId.of("Asia/Kolkata")).getHour(); return h >= 7 && h < 23; }

    @Scheduled(fixedDelay = 600_000, initialDelay = 300_000)
    public void ping() {
        if (!enabled || url.isBlank() || !daytime(ZonedDateTime.now())) return;
        http.sendAsync(HttpRequest.newBuilder(URI.create(url + "/api/auth/config")).timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.discarding())
                .exceptionally(e -> null);      // the next visit tries again
    }
}
