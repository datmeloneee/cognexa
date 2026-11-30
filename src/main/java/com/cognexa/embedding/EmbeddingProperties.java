package com.cognexa.embedding;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("app.embedding")`
public record EmbeddingProperties(boolean enabled, String accountId, String apiToken,
        @DefaultValue("@cf/qwen/qwen3-embedding-0.6b") String model,
        @DefaultValue("30s") Duration timeout, @DefaultValue("5") int maxAttempts) {
    public EmbeddingProperties {
        if (enabled && (accountId == null || !accountId.matches("[A-Za-z0-9_-]+")
                || apiToken == null || apiToken.isBlank())) {
            throw new IllegalArgumentException("Embedding requires ACCOUNT_ID and API_TOKEN");
        }
        if (model == null || model.isBlank() || model.length() > 100 || timeout == null
                || timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofMinutes(1)) > 0
                || maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("Invalid embedding model, timeout or retry limit");
        }
    }

    // Never let generated record.toString() expose the API token.
    @Override public String toString() {
        return "EmbeddingProperties[enabled=" + enabled + ", model=" + model + "]";
    }
}
