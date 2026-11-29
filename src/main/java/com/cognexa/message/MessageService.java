package com.cognexa.message;

import com.cognexa.access.AccessService;
import com.cognexa.dataaccess.entity.CommunityRole;
import com.cognexa.dataaccess.entity.MessageEntity;
import com.cognexa.dataaccess.repository.ChannelRepository;
import com.cognexa.dataaccess.repository.MessageRepository;
import com.cognexa.message.dto.EditMessageRequest;
import com.cognexa.message.dto.MessageDto;
import com.cognexa.message.dto.MessagePageDto;
import com.cognexa.message.dto.PostMessageRequest;
import com.cognexa.shared.web.ApiException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class MessageService {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;

    private final MessageRepository messages;
    private final ChannelRepository channels;
    private final AccessService access;

    public MessageService(MessageRepository messages, ChannelRepository channels, AccessService access) {
        this.messages = messages;
        this.channels = channels;
        this.access = access;
    }

    @Transactional
    public MessageDto post(UUID userId, UUID channelId, PostMessageRequest request) {
        access.requireMember(userId, communityIdOf(channelId));

        UUID replyToId = request.replyToId();
        if (replyToId != null) {
            boolean replyTargetExists = messages.findByIdAndChannelId(replyToId, channelId)
                    .filter(m -> !m.isDeleted())
                    .isPresent();
            if (!replyTargetExists) {
                throw ApiException.badRequest("Reply target not found in this channel");
            }
        }

        MessageEntity saved = messages.save(new MessageEntity(channelId, userId, request.content().strip(), replyToId));
        return MessageDto.from(saved);
    }

    /** Порция сообщений от новых к старым. before: id последнего уже полученного сообщения. */
    @Transactional(readOnly = true)
    public MessagePageDto list(UUID userId, UUID channelId, UUID before, Integer limit) {
        access.requireCanRead(userId, communityIdOf(channelId));

        int size = limit == null ? DEFAULT_LIMIT : Math.min(Math.max(limit, 1), MAX_LIMIT);

        // Запрашиваем на одну запись больше, чтобы узнать, есть ли следующая порция.
        List<MessageEntity> rows;
        if (before == null) {
            rows = messages.findByChannelIdAndDeletedAtIsNullOrderByCreatedAtDescIdDesc(channelId, Limit.of(size + 1));
        } else {
            MessageEntity cursor = messages.findByIdAndChannelId(before, channelId)
                    .orElseThrow(() -> ApiException.badRequest("Unknown cursor"));
            rows = messages.findOlderThan(channelId, cursor.getCreatedAt(), cursor.getId(), Limit.of(size + 1));
        }

        boolean hasMore = rows.size() > size;
        List<MessageDto> items = rows.stream().limit(size).map(MessageDto::from).toList();
        UUID nextCursor = hasMore ? items.getLast().id() : null;
        return new MessagePageDto(items, nextCursor);
    }

    /** Править своё сообщение может только автор. */
    @Transactional
    public MessageDto edit(UUID userId, UUID messageId, EditMessageRequest request) {
        MessageEntity message = findActive(messageId);
        access.requireMember(userId, communityIdOf(message.getChannelId()));
        if (!message.getAuthorId().equals(userId)) {
            throw ApiException.forbidden();
        }
        message.edit(request.content().strip());
        return MessageDto.from(message);
    }

    /** Удалить может автор, а также владелец, админ и модератор сообщества. */
    @Transactional
    public void delete(UUID userId, UUID messageId) {
        MessageEntity message = findActive(messageId);
        CommunityRole role = access.requireMember(userId, communityIdOf(message.getChannelId()));
        if (!message.getAuthorId().equals(userId) && !role.canModerate()) {
            throw ApiException.forbidden();
        }
        message.markDeleted();
    }

    private MessageEntity findActive(UUID messageId) {
        return messages.findById(messageId)
                .filter(m -> !m.isDeleted())
                .orElseThrow(ApiException::notFound);
    }

    /** Сообщество определяем по каналу из БД, а не по данным клиента. */
    private UUID communityIdOf(UUID channelId) {
        return channels.findCommunityId(channelId).orElseThrow(ApiException::notFound);
    }
}
