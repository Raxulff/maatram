package org.maatram.model;

import jakarta.persistence.*;

@Entity
@Table(name = "event_instructions")
public class EventInstruction {
    public enum Type { VIDEO, NOTE }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "event_id") @com.fasterxml.jackson.annotation.JsonIgnore
    private Event event;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private Type type;
    @Column(length = 4000, nullable = false) private String urlOrText;

    public Long getId() { return id; }
    public Event getEvent() { return event; } public void setEvent(Event v) { event = v; }
    public Type getType() { return type; } public void setType(Type v) { type = v; }
    public String getUrlOrText() { return urlOrText; } public void setUrlOrText(String v) { urlOrText = v; }
}
