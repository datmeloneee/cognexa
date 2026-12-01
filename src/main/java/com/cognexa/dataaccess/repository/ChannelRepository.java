package com.cognexa.dataaccess.repository;

import com.cognexa.dataaccess.entity.ChannelEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface ChannelRepository extends JpaRepository<ChannelEntity, UUID> {
    org.springframework.data.domain.Slice<ChannelEntity> findByCommunityIdOrderByCreatedAtAscIdAsc(
            UUID communityId,org.springframework.data.domain.Pageable pageable);

    /** Сообщество, которому принадлежит канал. Сообщество всегда определяем по каналу, а не по данным клиента. */
    @Query("select c.communityId from ChannelEntity c where c.id = :channelId")
    Optional<UUID> findCommunityId(UUID channelId);
}
