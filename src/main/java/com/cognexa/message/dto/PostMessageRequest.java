package com.cognexa.message.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record PostMessageRequest(
        @NotBlank @Size(max = 10_000) String content,
        UUID replyToId) {
}
