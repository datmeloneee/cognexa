package com.cognexa.dataaccess.repository;

import com.cognexa.dataaccess.entity.CommunityMemberEntity;
import com.cognexa.dataaccess.entity.CommunityMemberId;
import com.cognexa.dataaccess.entity.CommunityRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;

import java.util.Optional;
import java.util.UUID;

public interface CommunityMemberRepository extends JpaRepository<CommunityMemberEntity, CommunityMemberId> {
    Slice<CommunityMemberEntity> findByIdCommunityIdOrderByJoinedAtAscIdUserIdAsc(UUID communityId, Pageable pageable);

    /** Роль пользователя в сообществе или пусто, если он не участник. */
    @Query("""
            select m.role from CommunityMemberEntity m
            where m.id.communityId = :communityId and m.id.userId = :userId
            """)
    Optional<CommunityRole> findRole(UUID communityId, UUID userId);
}
