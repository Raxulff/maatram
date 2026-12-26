package org.maatram.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.maatram.model.Notification;
import org.maatram.model.PushSubscription;
import org.maatram.repository.PushSubscriptionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Sends every saved in-app notification to the person's phone too, if they turned phone alerts on.
 * Runs in the background after the saving transaction commits, and never breaks the caller.
 * Switch off with maatram.push.enabled=false (the tests do).
 */
@Service
public class PushService {
    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    private final boolean enabled;
    private final PushSubscriptionRepository subscriptions;
    private final PushSender sender;
    private final ObjectMapper json = new ObjectMapper();
    private final ExecutorService pool;

    public PushService(@Value("${maatram.push.enabled:true}") boolean enabled, PushSubscriptionRepository subscriptions, PushSender sender) {
        this.enabled = enabled; this.subscriptions = subscriptions; this.sender = sender;
        AtomicInteger n = new AtomicInteger();
        this.pool = Executors.newFixedThreadPool(2, r -> { Thread t = new Thread(r, "push-" + n.incrementAndGet()); t.setDaemon(true); return t; });
    }

    @PreDestroy void stop() { pool.shutdown(); }

    /** Called by NotificationPushListener for every Notification that is saved, wherever it was made. */
    public void notificationSaved(Notification n) {
        if (!enabled || n == null || n.getUserId() == null) return;
        String url = n.getEventId() != null ? "/#/events/" + n.getEventId() : AutoJoinService.ENDS.equals(n.getType()) || AutoJoinService.OFF.equals(n.getType()) ? "/#/availability" : "/";
        Long userId = n.getUserId(); String body = n.getMessage();
        try {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCommit() { send(userId, "Maatram", body, url); }
                });
            } else send(userId, "Maatram", body, url);
        } catch (Exception e) { log.warn("Phone alert not queued: {}", e.getMessage()); }
    }

    /** Queues one alert for every phone/browser of this person and returns at once. */
    public void send(Long userId, String title, String body, String url) {
        if (!enabled || userId == null) return;
        try { pool.execute(() -> deliver(userId, title, body, url)); }
        catch (Exception e) { log.warn("Phone alert not queued: {}", e.getMessage()); }
    }

    private void deliver(Long userId, String title, String body, String url) {
        try {
            List<PushSubscription> subs = subscriptions.findByUserId(userId);
            if (subs.isEmpty()) return;
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("title", title); p.put("body", body); p.put("url", url == null ? "/" : url);
            String payload = json.writeValueAsString(p);
            for (PushSubscription s : subs) {
                try {
                    int code = sender.send(s, payload);
                    if (code == 404 || code == 410) subscriptions.delete(s);          // the phone unsubscribed or the app was removed
                    else if (code >= 400) log.warn("Phone alert refused ({}) for subscription {}", code, s.getId());
                } catch (Exception e) { log.warn("Phone alert failed for subscription {}: {}", s.getId(), e.getMessage()); }
            }
        } catch (Exception e) { log.warn("Phone alerts failed for user {}: {}", userId, e.getMessage()); }
    }
}
