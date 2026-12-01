package org.maatram.service;

import org.maatram.model.PushSubscription;

/** Delivers one payload to one phone/browser and returns the push service's HTTP status. */
public interface PushSender {
    int send(PushSubscription subscription, String payloadJson) throws Exception;
}
