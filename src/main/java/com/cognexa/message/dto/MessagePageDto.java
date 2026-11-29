package com.cognexa.message.dto;

import java.util.List;
import java.util.UUID;

/** Порция сообщений от новых к старым. nextCursor = id для запроса следующей порции или null, если больше нет. */
public record MessagePageDto(List<MessageDto> items, UUID nextCursor) {
}
