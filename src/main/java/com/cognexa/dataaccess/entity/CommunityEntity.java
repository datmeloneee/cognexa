package com.cognexa.dataaccess.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.PrePersist;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Getter
@Table(name = "communities")
public class CommunityEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column
    private String description;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CommunityVisibility visibility;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CommunityEntity() {
    }

    public CommunityEntity(String name, String description, CommunityVisibility visibility, UUID creator) {
        this.createdBy = creator;
        update(name, description, visibility);
    }

    public void update(String name, String description, CommunityVisibility visibility) {
        this.name = name.strip();
        this.description = description == null ? null : description.strip();
        this.visibility = visibility;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }

}
