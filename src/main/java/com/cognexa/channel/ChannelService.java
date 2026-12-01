package com.cognexa.channel;

import com.cognexa.access.AccessService;
import com.cognexa.channel.ChannelController.*;
import com.cognexa.community.CommunityDtos.PageDto;
import com.cognexa.dataaccess.entity.ChannelEntity;
import com.cognexa.dataaccess.repository.*;
import com.cognexa.shared.web.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
@Transactional(readOnly=true)
public class ChannelService {
    private final ChannelRepository channels;
    private final CommunityRepository communities;
    private final AccessService access;
    public ChannelService(ChannelRepository channels,CommunityRepository communities,AccessService access) {
        this.channels=channels; this.communities=communities; this.access=access;
    }
    public PageDto<ChannelDto> list(UUID actor,UUID id,int page,int size) {
        access.requireCanRead(actor,id);
        if (page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) throw ApiException.badRequest("Invalid page or size");
        var slice=channels.findByCommunityIdOrderByCreatedAtAscIdAsc(id,PageRequest.of(page,size));
        return new PageDto<>(slice.map(this::dto).getContent(),page,slice.hasNext());
    }
    @Transactional public ChannelDto create(UUID actor,UUID community,WriteChannel body) {
        communities.lockById(community).orElseThrow(ApiException::notFound);
        access.requireManager(actor,community);
        return save(new ChannelEntity(community,actor,body.name(),body.description()));
    }
    @Transactional public ChannelDto update(UUID actor,UUID id,WriteChannel body) {
        UUID community=channels.findCommunityId(id).orElseThrow(ApiException::notFound);
        communities.lockById(community).orElseThrow(ApiException::notFound);
        access.requireManager(actor,community);
        var channel=channels.findById(id).orElseThrow(ApiException::notFound);
        channel.update(body.name(),body.description()); return save(channel);
    }
    @Transactional public void delete(UUID actor,UUID id) {
        UUID community=channels.findCommunityId(id).orElseThrow(ApiException::notFound);
        communities.lockById(community).orElseThrow(ApiException::notFound);
        access.requireManager(actor,community); channels.deleteById(id);
    }
    private ChannelDto save(ChannelEntity channel) {
        try { return dto(channels.saveAndFlush(channel)); }
        catch (DataIntegrityViolationException e) { throw ApiException.conflict("Channel name is already in use"); }
    }
    private ChannelDto dto(ChannelEntity c) { return new ChannelDto(c.getId(),c.getCommunityId(),c.getName(),c.getDescription(),c.getCreatedAt()); }
}
