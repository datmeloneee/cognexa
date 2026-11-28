package com.cognexa.dataaccess.repository;

import com.cognexa.dataaccess.entity.MessageEntity;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MessageRepository extends JpaRepository<MessageEntity, UUID> {

    Optional<MessageEntity> findByIdAndChannelId(UUID id, UUID channelId);

    List<MessageEntity> findByChannelIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(UUID channelId, Limit limit);

    @Query("""
        select m from MessageEntity m
        where m.channelId = :channelId and m.deletedAt is null
          and (m.createdAt < :createdAt or (m.createdAt = :createdAt and m.id < :id))
        order by m.createdAt desc, m.id desc
        """)
    List<MessageEntity> findOlderThan(UUID channelId, Instant createdAt, UUID id, Limit limit);
}
