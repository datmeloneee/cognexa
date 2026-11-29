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
     * Писать, править и удалять может только участник. Возвращает его роль.
     * Не участнику публичного сообщества отвечаем 403 (оно ему видно), закрытого: 404.
     */
    public CommunityRole requireMember(UUID userId, UUID communityId) {
        CommunityEntity community = communities.findById(communityId).orElseThrow(ApiException::notFound);
        return members.findRole(communityId, userId).orElseThrow(() ->
                community.getVisibility() == CommunityVisibility.PUBLIC
                        ? ApiException.forbidden()
                        : ApiException.notFound());
    }
}
