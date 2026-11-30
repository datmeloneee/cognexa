package com.cognexa.community;

import com.cognexa.dataaccess.entity.*;
import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CommunityDtos {
    private CommunityDtos() {}

    public record WriteCommunity(@NotBlank @Size(max = 100) String name,
                                 @Size(max = 5000) String description,
                                 @NotNull CommunityVisibility visibility) {}

    public record AssignRole(@NotNull CommunityRole role) {}

    public record AddMember(@NotNull UUID userId, @NotNull CommunityRole role) {}

    public record TransferOwnership(@NotNull UUID userId) {}

    public record CommunityDto(UUID id, String name, String description, CommunityVisibility visibility,
                                UUID createdBy, Instant createdAt) {
        public static CommunityDto from(CommunityEntity community) {
            return new CommunityDto(community.getId(), community.getName(), community.getDescription(),
                    community.getVisibility(), community.getCreatedBy(), community.getCreatedAt());
        }
    }

    public record MemberDto(UUID userId, CommunityRole role, Instant joinedAt) {
        public static MemberDto from(CommunityMemberEntity member) {
            return new MemberDto(member.getId().getUserId(), member.getRole(), member.getJoinedAt());
        }
    }

    public record PageDto<T>(List<T> items, int page, boolean hasMore) {}
}
