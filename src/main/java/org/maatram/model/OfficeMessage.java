package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

/** A message an anchor, zone in-charge or the office sent to their students. */
@Entity
@Table(name = "office_messages")
public class OfficeMessage {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false) private Long senderId;
    @Column(nullable = false, length = 1000) private String text;
    @Column(length = 200) private String audience;
    private int recipients;
    @Column(nullable = false) private Instant sentAt = Instant.now();

    public Long getId() { return id; }
    public Long getSenderId() { return senderId; } public void setSenderId(Long v) { senderId = v; }
    public String getText() { return text; } public void setText(String v) { text = v; }
    public String getAudience() { return audience; } public void setAudience(String v) { audience = v; }
    public int getRecipients() { return recipients; } public void setRecipients(int v) { recipients = v; }
    public Instant getSentAt() { return sentAt; }
}
