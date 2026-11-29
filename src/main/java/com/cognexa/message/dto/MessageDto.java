package com.cognexa.message.dto;

import com.cognexa.dataaccess.entity.MessageEntity;

import java.time.Instant;
import java.util.UUID;

public record MessageDto(
        UUID id,
        UUID channelId,
        UUID authorId,
        String content,
        UUID replyToId,
        Instant createdAt,
        Instant updatedAt) {

    public static MessageDto from(MessageEntity m) {
        return new MessageDto(m.getId(), m.getChannelId(), m.getAuthorId(), m.getContent(),
                m.getReplyToId(), m.getCreatedAt(), m.getUpdatedAt());
    }
}
