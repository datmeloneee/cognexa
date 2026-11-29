package com.cognexa.dataaccess.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;

import java.time.Instant;

@Entity
@Getter
@Table(name = "community_members")
public class CommunityMemberEntity {

    @EmbeddedId
    private CommunityMemberId id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CommunityRole role;

    @Column(name = "joined_at", nullable = false, updatable = false)
    private Instant joinedAt;

    protected CommunityMemberEntity() {
    }

    public CommunityMemberEntity(CommunityMemberId id, CommunityRole role) {
        this.id = id;
        this.role = role;
        this.joinedAt = Instant.now();
    }

    public void changeRole(CommunityRole role) {
        this.role = role;
    }

}
