package com.cognexa.dataaccess.repository;

import com.cognexa.dataaccess.entity.CommunityEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import jakarta.persistence.LockModeType;
import java.util.Optional;

import java.util.UUID;

public interface CommunityRepository extends JpaRepository<CommunityEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CommunityEntity c where c.id = :id")
    Optional<CommunityEntity> lockById(UUID id);

    @Query("""
            select c from CommunityEntity c where c.visibility = com.cognexa.dataaccess.entity.CommunityVisibility.PUBLIC
            or exists (select m from CommunityMemberEntity m where m.id.communityId = c.id and m.id.userId = :userId)
            order by c.createdAt desc, c.id desc
            """)
    Slice<CommunityEntity> findVisible(UUID userId, Pageable pageable);
}
