package org.maatram.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "events")
public class Event {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false) private String title;
    @Column(length = 4000) private String description;
    @Column(nullable = false) private String venue;
    private String zone;
    @Column(nullable = false) private Instant startAt;
    @Column(nullable = false) private Instant endAt;
    @Column(nullable = false) private Instant applyDeadline;
    @Column(nullable = false) private Integer capacity;
    @Column(nullable = false) private Integer buffer = 0;
    private String whatsappLink;
    @Column(length = 1000) private String locationLink;
    /** Venue position, used to keep events within each student's travel range. */
    private Double venueLat;
    private Double venueLng;
    /** A home visit (physical verification): one student, and the address stays hidden until a student is assigned. */
    private Boolean privateVisit;
    /** Who gets seats first: EQUAL (everybody gets a turn, see Allocator; the default) or MORE_POINTS (experienced first). */
    @Column(length = 16) private String priority;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private EventStatus status = EventStatus.DRAFT;
    private Long createdBy;
    /** When the seats were given the first time: the order in which credits come and go. */
    private Instant seatsAt;
    /** Set for a practice run (see PracticeService): sample students go through the whole way in a few minutes. It is left out of everything that counts. */
    private Instant practiceFrom;

    public Long getId() { return id; }
    @com.fasterxml.jackson.annotation.JsonIgnore public boolean homeVisit() { return Boolean.TRUE.equals(privateVisit); } public void setPrivateVisit(Boolean v) { privateVisit = v; }
    public Boolean getPrivateVisit() { return privateVisit; }
    public String getPriority() { return "MORE_POINTS".equals(priority) ? "MORE_POINTS" : "EQUAL"; } public void setPriority(String v) { priority = v; }
    public Instant getSeatsAt() { return seatsAt; } public void setSeatsAt(Instant v) { seatsAt = v; }
    public Instant getPracticeFrom() { return practiceFrom; } public void setPracticeFrom(Instant v) { practiceFrom = v; }
    public boolean practice() { return practiceFrom != null; }
    /** The place for lists, files and messages: the address of a home visit is never in them. */
    @com.fasterxml.jackson.annotation.JsonIgnore public String shownVenue() { return homeVisit() ? "Home visit, private address" : venue; }
    /** Its day is over and nobody ever got a seat. */
    @com.fasterxml.jackson.annotation.JsonIgnore public boolean notHeld() { return (status == EventStatus.DRAFT || status == EventStatus.PUBLISHED || status == EventStatus.APPLICATIONS_CLOSED) && endAt.isBefore(Instant.now()); }
    @com.fasterxml.jackson.annotation.JsonIgnore public boolean morePointsFirst() { return "MORE_POINTS".equals(priority); }
    public String getTitle() { return title; } public void setTitle(String v) { title = v; }
    public String getDescription() { return description; } public void setDescription(String v) { description = v; }
    public String getVenue() { return venue; } public void setVenue(String v) { venue = v; }
    public String getZone() { return zone; } public void setZone(String v) { zone = v; }
    public Instant getStartAt() { return startAt; } public void setStartAt(Instant v) { startAt = v; }
    public Instant getEndAt() { return endAt; } public void setEndAt(Instant v) { endAt = v; }
    public Instant getApplyDeadline() { return applyDeadline; } public void setApplyDeadline(Instant v) { applyDeadline = v; }
    public Integer getCapacity() { return capacity; } public void setCapacity(Integer v) { capacity = v; }
    public Integer getBuffer() { return buffer; } public void setBuffer(Integer v) { buffer = v; }
    public String getLocationLink() { return locationLink; } public void setLocationLink(String v) { locationLink = v; }
    public Double getVenueLat() { return venueLat; } public void setVenueLat(Double v) { venueLat = v; }
    public Double getVenueLng() { return venueLng; } public void setVenueLng(Double v) { venueLng = v; }
    public String getWhatsappLink() { return whatsappLink; } public void setWhatsappLink(String v) { whatsappLink = v; }
    public EventStatus getStatus() { return status; } public void setStatus(EventStatus v) { status = v; }
    public Long getCreatedBy() { return createdBy; } public void setCreatedBy(Long v) { createdBy = v; }
}
