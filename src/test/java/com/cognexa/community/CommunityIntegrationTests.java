package com.cognexa.community;

import com.cognexa.access.AccessService;
import com.cognexa.community.CommunityDtos.*;
import com.cognexa.dataaccess.entity.*;
import com.cognexa.dataaccess.repository.*;
import com.cognexa.security.AuthCookies;
import com.cognexa.security.JwtTokenService;
import com.cognexa.shared.web.ApiException;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.cognexa.dataaccess.entity.CommunityRole.*;
import static com.cognexa.dataaccess.entity.CommunityVisibility.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CommunityIntegrationTests {
    @Autowired CommunityService service;
    @Autowired AccessService access;
    @Autowired CommunityMemberRepository members;
    @Autowired CommunityRepository communities;
    @Autowired UserRepository users;
    @Autowired JwtTokenService tokens;
    @Autowired MockMvc mvc;
    @Autowired com.cognexa.channel.ChannelService channelService;
    private UUID owner;
    private UUID admin;
    private UUID moderator;
    private UUID member;
    private UUID outsider;
    private UUID id;

    @Test void channelsCanBeManagedByOwnersAndAdminsAndReadByPublicVisitors() {
        var channel=channelService.create(owner,id,new com.cognexa.channel.ChannelController.WriteChannel("general","Общий канал"));
        assertThat(channelService.list(outsider,id,0,50).items()).hasSize(1);
        denied(403,()->channelService.create(member,id,new com.cognexa.channel.ChannelController.WriteChannel("forbidden",null)));
        channelService.update(admin,channel.id(),new com.cognexa.channel.ChannelController.WriteChannel("renamed","Новая тема"));
        assertThat(channelService.list(owner,id,0,50).items().getFirst().name()).isEqualTo("renamed");
        denied(403,()->channelService.delete(moderator,channel.id()));
        channelService.delete(owner,channel.id());
        assertThat(channelService.list(owner,id,0,50).items()).isEmpty();
    }

    @Test void privateChannelMetadataAndAddingMembersByEmailFollowPermissions() {
        service.update(owner,id,write(PRIVATE));
        denied(404,()->channelService.list(outsider,id,0,50));
        var email=users.findById(outsider).orElseThrow().getEmail();
        denied(403,()->service.addByEmail(member,id,new AddByEmail(email,MEMBER)));
        service.addByEmail(admin,id,new AddByEmail(email,MEMBER));
        assertThat(service.members(owner,id,0,100).items()).anySatisfy(m->{
            assertThat(m.userId()).isEqualTo(outsider); assertThat(m.username()).isEqualTo("outsider");
        });
        assertThat(channelService.list(outsider,id,0,50).items()).isEmpty();
    }

    @Test void frontendAssetsArePublicEvenWithAnExpiredAuthCookie() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/assets/app.js").cookie(new Cookie(AuthCookies.ACCESS_TOKEN,"expired")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/communities").cookie(new Cookie(AuthCookies.ACCESS_TOKEN,"expired")))
                .andExpect(status().isUnauthorized());
    }

    @BeforeEach
    void setup() {
        owner = user("owner");
        admin = user("admin");
        moderator = user("moderator");
        member = user("member");
        outsider = user("outsider");
        id = service.create(owner, write(PUBLIC)).id();
        service.addMember(owner, id, new AddMember(admin, ADMIN));
        service.addMember(owner, id, new AddMember(moderator, MODERATOR));
        service.addMember(owner, id, new AddMember(member, MEMBER));
    }

    @Test
    void creatorIsOwnerAndOnlyVisibleCommunitiesAreListed() {
        UUID hidden = service.create(owner, write(PRIVATE)).id();
        assertThat(role(owner)).isEqualTo(OWNER);
        assertThat(service.list(outsider, 0, 50).items()).extracting(CommunityDto::id).containsExactly(id);
        assertThat(service.list(owner, 0, 50).items()).extracting(CommunityDto::id).contains(id, hidden);
        denied(404, () -> service.get(outsider, hidden));
        denied(404, () -> service.join(outsider, hidden));
        denied(404, () -> access.permissions(outsider, hidden));
        service.addMember(owner, hidden, new AddMember(outsider, MEMBER));
        assertThat(service.get(outsider, hidden).visibility()).isEqualTo(PRIVATE);
        assertThat(service.list(outsider, 0, 50).items()).hasSize(2);
    }

    @Test
    void publicJoinIsIdempotentAndLeaveImmediatelyRevokesWriteAccess() {
        assertThat(access.permissions(outsider, id).canJoin()).isTrue();
        assertThat(access.permissions(outsider, id).canPostMessages()).isFalse();
        var first = service.join(outsider, id);
        assertThat(first.role()).isEqualTo(MEMBER);
        assertThat(service.join(outsider, id)).isEqualTo(first);
        access.requireMember(outsider, id);
        service.leave(outsider, id);
        denied(403, () -> access.requireMember(outsider, id));
        denied(409, () -> service.leave(owner, id));
        assertThat(role(owner)).isEqualTo(OWNER);
    }

    @Test
    void settingsAndVisibilityRequireManagerAndDeletionRequiresOwner() {
        denied(403, () -> service.update(member, id, write(PRIVATE)));
        denied(403, () -> service.update(moderator, id, write(PRIVATE)));
        denied(403, () -> service.delete(admin, id));
        service.update(admin, id, write(PRIVATE));
        denied(404, () -> service.get(outsider, id));
        denied(404, () -> service.update(outsider, id, write(PUBLIC)));
        assertThat(access.permissions(member, id).canRead()).isTrue();
        service.update(owner, id, write(PUBLIC));
        assertThat(service.get(outsider, id).visibility()).isEqualTo(PUBLIC);
        service.delete(owner, id);
        communities.flush();
        assertThat(communities.findById(id)).isEmpty();
    }

    @Test
    void adminsCannotEscalateOrManagePeersAndOwners() {
        denied(403, () -> service.changeRole(admin, id, member, new AssignRole(ADMIN)));
        denied(403, () -> service.changeRole(admin, id, admin, new AssignRole(MEMBER)));
        denied(403, () -> service.removeMember(admin, id, owner));
        denied(403, () -> service.addMember(admin, id, new AddMember(outsider, ADMIN)));
        denied(403, () -> service.addMember(owner, id, new AddMember(outsider, OWNER)));
        denied(403, () -> service.changeRole(owner, id, member, new AssignRole(OWNER)));
        denied(403, () -> service.removeMember(owner, id, owner));
        service.changeRole(admin, id, member, new AssignRole(MODERATOR));
        assertThat(role(member)).isEqualTo(MODERATOR);
        service.removeMember(admin, id, member);
        assertThat(members.findRole(id, member)).isEmpty();
        service.addMember(admin, id, new AddMember(outsider, MEMBER));
        service.changeRole(owner, id, outsider, new AssignRole(ADMIN));
        denied(403, () -> service.removeMember(admin, id, outsider));
        service.removeMember(owner, id, outsider);
    }

    @Test
    void onlyOwnerCanTransferOwnershipToExistingActiveMember() {
        denied(403, () -> service.transfer(admin, id, member));
        denied(404, () -> service.transfer(owner, id, outsider));
        denied(400, () -> service.transfer(owner, id, owner));
        assertThat(service.transfer(owner, id, member).role()).isEqualTo(OWNER);
        assertThat(role(owner)).isEqualTo(ADMIN);
        assertThat(role(member)).isEqualTo(OWNER);
        denied(403, () -> service.delete(owner, id));
        denied(409, () -> service.leave(member, id));
        service.leave(owner, id);
        assertThat(members.findRole(id, owner)).isEmpty();
    }

    @Test
    void membersCannotManageMembershipAndPrivateMemberListsAreHidden() {
        denied(403, () -> service.addMember(member, id, new AddMember(outsider, MEMBER)));
        denied(403, () -> service.removeMember(moderator, id, member));
        denied(403, () -> service.members(outsider, id, 0, 50));
        assertThat(service.members(member, id, 0, 2).hasMore()).isTrue();
        assertThat(service.members(member, id, 1, 2).items()).hasSize(2);
        service.update(owner, id, write(PRIVATE));
        denied(404, () -> service.members(outsider, id, 0, 50));
        denied(409, () -> service.addMember(owner, id, new AddMember(member, MEMBER)));
        denied(404, () -> service.addMember(owner, id, new AddMember(UUID.randomUUID(), MEMBER)));
    }

    @Test
    void messageReadWriteAndModerationFollowTheSameMembershipRules() {
        access.requireCanRead(outsider, id);
        denied(403, () -> access.requireMember(outsider, id));
        access.requireCanDeleteMessage(member, id, member);
        denied(403, () -> access.requireCanDeleteMessage(member, id, admin));
        access.requireCanDeleteMessage(moderator, id, member);
        access.requireCanDeleteMessage(admin, id, member);
        access.requireCanDeleteMessage(owner, id, member);
        service.update(owner, id, write(PRIVATE));
        denied(404, () -> access.requireCanRead(outsider, id));
    }

    @Test
    void httpApiRequiresAuthenticationCsrfAndValidInput() throws Exception {
        mvc.perform(get("/api/communities")).andExpect(status().isUnauthorized());
        var cookie = new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(users.findById(owner).orElseThrow()));
        mvc.perform(post("/api/communities").cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"test\",\"visibility\":\"PUBLIC\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(withCsrf(post("/api/communities")).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  \",\"visibility\":\"PUBLIC\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(withCsrf(post("/api/communities")).cookie(cookie).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"new\",\"visibility\":\"PRIVATE\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.visibility").value("PRIVATE"));
        mvc.perform(get("/api/communities/" + id + "/permissions").cookie(cookie))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("OWNER"))
                .andExpect(jsonPath("$.canDeleteCommunity").value(true));
        mvc.perform(get("/api/communities?size=101").cookie(cookie)).andExpect(status().isBadRequest());
    }

    private UUID user(String name) {
        return users.save(new UserEntity(name, name + "@example.com", "unused-test-hash")).getId();
    }

    private CommunityRole role(UUID user) {
        return members.findRole(id, user).orElseThrow();
    }

    private WriteCommunity write(CommunityVisibility visibility) {
        return new WriteCommunity(" Community ", "description", visibility);
    }

    private void denied(int status, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getStatus().value()).isEqualTo(status));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse();
        String token = JsonPath.read(response.getContentAsString(), "$.token");
        return request.cookie(response.getCookie("cognexa_csrf")).header("X-XSRF-TOKEN", token);
    }
}
