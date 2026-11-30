package org.maatram.model;

import jakarta.persistence.*;

/** A college Maatram works with, and the zone it belongs to. Students pick one; their contacts follow from it. */
@Entity
@Table(name = "colleges")
public class College {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true) private String name;
    @Column(nullable = false) private String zone;
    public College() {}
    public College(String name, String zone) { this.name = name; this.zone = zone; }
    public Long getId() { return id; }
    public String getName() { return name; } public void setName(String v) { name = v; }
    public String getZone() { return zone; } public void setZone(String v) { zone = v; }
    @PostPersist @PostUpdate @PostRemove
    void changed() { org.maatram.service.CollegeIndex.changed(); }
}
