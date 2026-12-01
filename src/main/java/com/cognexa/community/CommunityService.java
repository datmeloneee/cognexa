package com.cognexa.community;

import com.cognexa.access.AccessService;
import com.cognexa.community.CommunityDtos.*;
import com.cognexa.dataaccess.entity.*;
import com.cognexa.dataaccess.repository.*;
import com.cognexa.shared.web.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class CommunityService {
    private final CommunityRepository communities;
    private final CommunityMemberRepository members;
    private final UserRepository users;
    private final AccessService access;

    public CommunityService(CommunityRepository communities, CommunityMemberRepository members,
                             UserRepository users, AccessService access) {
        this.communities = communities;
        this.members = members;
        this.users = users;
        this.access = access;
    }

    @Transactional
    public CommunityDto create(UUID actor, WriteCommunity body) {
        CommunityEntity community = communities.save(new CommunityEntity(body.name(), body.description(), body.visibility(), actor));
        members.save(new CommunityMemberEntity(new CommunityMemberId(community.getId(), actor), CommunityRole.OWNER));
        return CommunityDto.from(community);
    }

    public PageDto<CommunityDto> list(UUID actor, int page, int size) {
        var result = communities.findVisible(actor, paging(page, size));
        return new PageDto<>(result.map(CommunityDto::from).getContent(), page, result.hasNext());
    }

    public CommunityDto get(UUID actor, UUID id) {
        access.requireCanRead(actor, id);
        return CommunityDto.from(communities.findById(id).orElseThrow(ApiException::notFound));
    }

    @Transactional
    public CommunityDto update(UUID actor, UUID id, WriteCommunity body) {
        CommunityEntity community = lock(id);
        access.requireManager(actor, id);
        community.update(body.name(), body.description(), body.visibility());
        return CommunityDto.from(community);
    }

    @Transactional
    public void delete(UUID actor, UUID id) {
        CommunityEntity community = lock(id);
        access.requireOwner(actor, id);
        // PostgreSQL foreign keys cascade to memberships, channels, messages, documents and AI data.
        communities.delete(community);
    }

    public PageDto<MemberDto> members(UUID actor, UUID id, int page, int size) {
        access.requireMember(actor, id);
        var result = members.findByIdCommunityIdOrderByJoinedAtAscIdUserIdAsc(id, paging(page, size));
        var names=users.findAllById(result.stream().map(m->m.getId().getUserId()).toList()).stream()
                .collect(java.util.stream.Collectors.toMap(UserEntity::getId,UserEntity::getUsername));
        return new PageDto<>(result.map(m->MemberDto.from(m,names.get(m.getId().getUserId()))).getContent(), page, result.hasNext());
    }

    @Transactional
    public MemberDto join(UUID actor, UUID id) {
        lock(id);
        var existing = members.findById(new CommunityMemberId(id, actor));
        if (existing.isPresent()) return MemberDto.from(existing.get());
        access.requireCanJoin(id);
        return MemberDto.from(members.save(new CommunityMemberEntity(new CommunityMemberId(id, actor), CommunityRole.MEMBER)));
    }

    @Transactional
    public void leave(UUID actor, UUID id) {
        lock(id);
        access.requireCanLeave(actor, id);
        members.delete(member(id, actor));
    }

    @Transactional
    public MemberDto addMember(UUID actor, UUID id, AddMember body) {
        lock(id);
        access.requireCanManageMember(actor, id, null, body.role());
        if (!users.findById(body.userId()).filter(UserEntity::isActive).isPresent()) throw ApiException.notFound();
        var key = new CommunityMemberId(id, body.userId());
        if (members.existsById(key)) throw ApiException.conflict("User is already a member");
        return MemberDto.from(members.save(new CommunityMemberEntity(key, body.role())));
    }

    @Transactional
    public MemberDto addByEmail(UUID actor,UUID id,AddByEmail body) {
        lock(id);
        access.requireCanManageMember(actor,id,null,body.role());
        var user=users.findByEmailIgnoreCase(body.email().strip()).filter(UserEntity::isActive).orElseThrow(ApiException::notFound);
        return addMember(actor,id,new AddMember(user.getId(),body.role()));
    }

    @Transactional
    public MemberDto changeRole(UUID actor, UUID id, UUID target, AssignRole body) {
        lock(id);
        access.requireManager(actor, id);
        CommunityMemberEntity member = member(id, target);
        access.requireCanManageMember(actor, id, member.getRole(), body.role());
        member.changeRole(body.role());
        return MemberDto.from(member);
    }

    @Transactional
    public void removeMember(UUID actor, UUID id, UUID target) {
        lock(id);
        access.requireManager(actor, id);
        CommunityMemberEntity member = member(id, target);
        access.requireCanManageMember(actor, id, member.getRole(), null);
        members.delete(member);
    }

    @Transactional
    public MemberDto transfer(UUID actor, UUID id, UUID target) {
        lock(id);
        access.requireOwner(actor, id);
        if (actor.equals(target)) throw ApiException.badRequest("Select another member as owner");
        CommunityMemberEntity successor = member(id, target);
        if (!users.findById(target).filter(UserEntity::isActive).isPresent()) throw ApiException.notFound();
        member(id, actor).changeRole(CommunityRole.ADMIN);
        successor.changeRole(CommunityRole.OWNER);
        return MemberDto.from(successor);
    }

    // Serializes all membership/role changes, including concurrent joins and ownership transfers.
    private CommunityEntity lock(UUID id) {
        return communities.lockById(id).orElseThrow(ApiException::notFound);
    }

    private CommunityMemberEntity member(UUID id, UUID user) {
        return members.findById(new CommunityMemberId(id, user)).orElseThrow(ApiException::notFound);
    }

    private PageRequest paging(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw ApiException.badRequest("page must be nonnegative; size must be between 1 and 100");
        }
        return PageRequest.of(page, size);
    }
}
