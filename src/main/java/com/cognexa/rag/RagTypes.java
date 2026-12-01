package com.cognexa.rag;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;

public final class RagTypes {
    private RagTypes() {}
    public enum ScopeType { CHANNEL, THREAD, COMMUNITY }
    public record AskRequest(@NotBlank @Size(max=2000) String question,
                             @NotNull ScopeType scopeType, @NotNull UUID scopeId) {}
    public record Scope(ScopeType type, UUID id, UUID communityId, UUID channelId) {}
    public record Evidence(UUID chunkId, UUID channelId, UUID messageId, UUID documentId,
                           int chunkIndex, String content, String title, Instant createdAt, double similarity) {}
    public record ContextSource(String label, Evidence evidence, String text) {}
    public record Prompt(String system, String user, List<ContextSource> sources, int estimatedTokens) {}
    public record Generation(String content, int inputTokens, int outputTokens, boolean usageReported) {}
    public record ValidatedAnswer(String answer, Set<String> sourceIds, boolean insufficientContext) {}
    public record SourceDto(String label, UUID chunkId, UUID channelId, UUID messageId, UUID documentId,
                            int chunkIndex, String title, String text, Instant createdAt,
                            double similarity, boolean cited, String url) {}
    public record AnswerDto(UUID id, String status, String outcome, String question, String answer,
                            String model, List<SourceDto> sources, int inputTokens, int outputTokens,
                            int estimatedInputTokens, boolean usageReported, String errorCode) {}
}
