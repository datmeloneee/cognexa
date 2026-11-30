package com.cognexa.access;

import com.cognexa.dataaccess.entity.CommunityEntity;
import com.cognexa.dataaccess.entity.CommunityRole;
import com.cognexa.dataaccess.entity.CommunityVisibility;
import com.cognexa.dataaccess.repository.CommunityMemberRepository;
import com.cognexa.dataaccess.repository.CommunityRepository;
import com.cognexa.shared.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Единственное место, где решается «можно ли пользователю». Другие сервисы вызывают его перед действием.
 * Закрытое сообщество для посторонних выглядит как несуществующее (404).
 */
@Service
@Transactional(readOnly = true)
public class AccessService {

    private final CommunityRepository communities;
    private final CommunityMemberRepository members;

    public AccessService(CommunityRepository communities, CommunityMemberRepository members) {
        this.communities = communities;
        this.members = members;
    }

    /** Читать может любой в публичном сообществе и участник в закрытом. */
    public void requireCanRead(UUID userId, UUID communityId) {
        CommunityEntity community = communities.findById(communityId).orElseThrow(ApiException::notFound);
        if (community.getVisibility() == CommunityVisibility.PUBLIC) {
            return;
        }
        if (members.findRole(communityId, userId).isEmpty()) {
            throw ApiException.notFound();
        }
    }

    /**
     * Писать и удалять может только участник. Возвращает его роль.
     * Не участнику публичного сообщества отвечаем 403 (оно ему видно), закрытого: 404.
     */
    public CommunityRole requireMember(UUID userId, UUID communityId) {
        CommunityEntity community = communities.findById(communityId).orElseThrow(ApiException::notFound);
        return members.findRole(communityId, userId).orElseThrow(() ->
                community.getVisibility() == CommunityVisibility.PUBLIC
                        ? ApiException.forbidden()
                        : ApiException.notFound());
    }

    public CommunityRole requireManager(UUID userId, UUID communityId) {
        CommunityRole role = requireMember(userId, communityId);
        if (role != CommunityRole.OWNER && role != CommunityRole.ADMIN) {
            throw ApiException.forbidden();
        }
        return role;
    }

    public void requireOwner(UUID userId, UUID communityId) {
        if (requireMember(userId, communityId) != CommunityRole.OWNER) {
            throw ApiException.forbidden();
        }
    }

    public void requireCanJoin(UUID communityId) {
        CommunityEntity community = communities.findById(communityId).orElseThrow(ApiException::notFound);
        if (community.getVisibility() != CommunityVisibility.PUBLIC) throw ApiException.notFound();
    }

    public void requireCanLeave(UUID userId, UUID communityId) {
        if (requireMember(userId, communityId) == CommunityRole.OWNER) {
            throw ApiException.conflict("Transfer ownership before leaving the community");
        }
    }

    /** Admins may manage members/moderators, but never owners or other admins. */
    public void requireCanManageMember(UUID userId, UUID communityId,
                                       CommunityRole targetRole, CommunityRole assignedRole) {
        CommunityRole actor = requireManager(userId, communityId);
        if (targetRole == CommunityRole.OWNER || assignedRole == CommunityRole.OWNER) {
            throw ApiException.forbidden();
        }
        if (actor == CommunityRole.ADMIN && (targetRole == CommunityRole.ADMIN || assignedRole == CommunityRole.ADMIN)) {
            throw ApiException.forbidden();
        }
    }

    public void requireCanDeleteMessage(UUID userId, UUID communityId, UUID authorId) {
        CommunityRole role = requireMember(userId, communityId);
        if (!userId.equals(authorId) && !role.canModerate()) {
            throw ApiException.forbidden();
        }
    }

    public void requireCanDeleteDocument(UUID userId, UUID communityId, UUID uploaderId) {
        requireCanDeleteMessage(userId, communityId, uploaderId);
    }

    public Permissions permissions(UUID userId, UUID communityId) {
        requireCanRead(userId, communityId);
        CommunityRole role = members.findRole(communityId, userId).orElse(null);
        boolean owner = role == CommunityRole.OWNER;
        boolean manager = owner || role == CommunityRole.ADMIN;
        return new Permissions(role, true, role != null, manager, manager,
                role != null && role.canModerate(), owner, owner, role == null, role != null && !owner);
    }

    public record Permissions(CommunityRole role, boolean canRead, boolean canPostMessages,
                              boolean canUpdateCommunity, boolean canManageMembers, boolean canModerateMessages,
                              boolean canDeleteCommunity, boolean canTransferOwnership,
                              boolean canJoin, boolean canLeave) {
    }
}
