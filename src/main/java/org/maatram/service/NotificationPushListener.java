package org.maatram.service;

import jakarta.persistence.PostPersist;
import org.maatram.model.Notification;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * JPA listener on Notification: whichever code saves a notification, it also goes out as a phone alert.
 * Hibernate gets this from Spring (SpringBeanContainer); PushService is looked up lazily to avoid a start-up cycle.
 */
@Component
public class NotificationPushListener {
    private final ObjectProvider<PushService> push;
    public NotificationPushListener(ObjectProvider<PushService> push) { this.push = push; }

    @PostPersist
    public void saved(Notification n) {
        try { PushService p = push.getIfAvailable(); if (p != null) p.notificationSaved(n); }
        catch (Exception ignored) { /* a phone alert must never break saving the notification */ }
    }
}
