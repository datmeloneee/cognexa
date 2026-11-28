package com.cognexa.dataaccess.entity;

import jakarta.persistence.*;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "messages")
@Getter
public class MessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "channel_id", nullable = false, updatable = false)
    private UUID channelId;

    @Column(name = "author_id", nullable = false, updatable = false)
    private UUID authorId;

    @Column(nullable = false)
    private String content;

    @Column(name = "reply_to_id", updatable = false)
    private UUID replyToId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected MessageEntity() {}                        // нужен для Hibernate

    public MessageEntity(UUID channelId, UUID authorId, String content, UUID replyToId) {
        this.channelId = channelId;
        this.authorId = authorId;
        this.content = content;
        this.replyToId = replyToId;
    }

    @PrePersist
    void onCreate() { createdAt = updatedAt = Instant.now(); }

    @PreUpdate
    void onUpdate() { updatedAt = Instant.now(); }

    public void edit(String newContent) { this.content = newContent; }
    public void markDeleted()           { this.deletedAt = Instant.now(); }
    public boolean isDeleted()          { return deletedAt != null; }

}
