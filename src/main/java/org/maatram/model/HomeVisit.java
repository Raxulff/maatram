package org.maatram.model;

import jakarta.persistence.*;

/** One family's home in a physical verification drive. Exactly one selected student is assigned to it. */
@Entity
@Table(name = "home_visits")
public class HomeVisit {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "event_id") @com.fasterxml.jackson.annotation.JsonIgnore
    private Event event;
    @Column(nullable = false, length = 150) private String family;
    @Column(nullable = false, length = 300) private String address;
    @Column(length = 1000) private String mapLink;
    private Double lat;
    private Double lng;
    @ManyToOne @JoinColumn(name = "student_id") @com.fasterxml.jackson.annotation.JsonIgnore
    private User student;

    public Long getId() { return id; }
    public Event getEvent() { return event; } public void setEvent(Event e) { event = e; }
    public String getFamily() { return family; } public void setFamily(String v) { family = v; }
    public String getAddress() { return address; } public void setAddress(String v) { address = v; }
    public String getMapLink() { return mapLink; } public void setMapLink(String v) { mapLink = v; }
    public Double getLat() { return lat; } public void setLat(Double v) { lat = v; }
    public Double getLng() { return lng; } public void setLng(Double v) { lng = v; }
    public User getStudent() { return student; } public void setStudent(User u) { student = u; }
}
