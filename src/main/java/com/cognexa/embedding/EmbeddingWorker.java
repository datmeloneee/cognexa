package com.cognexa.embedding;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;

@Component
@ConditionalOnProperty(name = "app.embedding.enabled", havingValue = "true")
public class EmbeddingWorker {
    private static final Logger log = LoggerFactory.getLogger(EmbeddingWorker.class);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final CloudflareEmbeddingClient client;
    private final EmbeddingProperties properties;

    public EmbeddingWorker(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                            CloudflareEmbeddingClient client, EmbeddingProperties properties) {
        this.jdbc = jdbc;
        this.tx = new TransactionTemplate(transactions);
        this.client = client;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${app.embedding.poll-delay:2000}", initialDelayString = "${app.embedding.initial-delay:5000}")
    public void poll() {
        for (int i = 0; i < 10 && !Thread.currentThread().isInterrupted(); i++) {
            if (!processOne()) break;
        }
    }

    public boolean processOne() {
        Claim claim = claim();
        if (claim == null) return false;
        try {
            var sources = jdbc.query("SELECT channel_id, content FROM messages WHERE id = ? AND deleted_at IS NULL",
                    (rs, n) -> new Source(rs.getObject(1, UUID.class), rs.getString(2)), claim.messageId());
            if (sources.isEmpty()) {
                jdbc.update("DELETE FROM embedding_jobs WHERE message_id = ? AND claim_token = ?", claim.messageId(), claim.token());
                return true;
            }
            Source source = sources.getFirst();
            List<String> parts = TextChunks.split(source.content());
            List<float[]> vectors = client.embed(claim.model(), parts);
            complete(claim, source, parts, vectors);
        } catch (EmbeddingFailure e) {
            fail(claim, e.getMessage(), e.retryable());
        } catch (RuntimeException e) {
            // Do not log SQL/provider exceptions: they can include message text or credentials.
            fail(claim, "EMBEDDING_PROCESSING_ERROR", true);
        }
        return true;
    }

    private Claim claim() {
        return tx.execute(status -> {
            jdbc.update("""
                    UPDATE embedding_jobs SET status = 'FAILED', last_error = 'LEASE_EXPIRED', updated_at = NOW(),
                        claim_token = NULL, locked_until = NULL
                    WHERE status = 'PROCESSING' AND locked_until < NOW() AND attempts >= ?
                    """, properties.maxAttempts());
            var claims = jdbc.query("""
                    WITH candidate AS (
                        SELECT message_id FROM embedding_jobs
                        WHERE attempts < ? AND ((status = 'PENDING' AND next_attempt_at <= NOW())
                           OR (status = 'PROCESSING' AND locked_until < NOW()))
                        ORDER BY next_attempt_at, message_id FOR UPDATE SKIP LOCKED LIMIT 1
                    )
                    UPDATE embedding_jobs j SET status = 'PROCESSING', attempts = attempts + 1,
                        claim_token = ?, locked_until = NOW() + INTERVAL '2 minutes', updated_at = NOW()
                    FROM candidate c WHERE j.message_id = c.message_id
                    RETURNING j.message_id, j.model, j.attempts, j.claim_token
                    """, (rs, n) -> new Claim(rs.getObject(1, UUID.class), rs.getString(2), rs.getInt(3), rs.getObject(4, UUID.class)),
                    properties.maxAttempts(), UUID.randomUUID());
            return claims.isEmpty() ? null : claims.getFirst();
        });
    }

    private void complete(Claim claim, Source source, List<String> parts, List<float[]> vectors) {
        tx.executeWithoutResult(status -> {
            // Same lock order as soft deletion: message first, then job. Recheck after HTTP completes.
            var active = jdbc.query("SELECT deleted_at IS NULL FROM messages WHERE id = ? FOR UPDATE",
                    (rs, n) -> rs.getBoolean(1), claim.messageId());
            var tokens = jdbc.query("SELECT claim_token FROM embedding_jobs WHERE message_id = ? FOR UPDATE",
                    (rs, n) -> rs.getObject(1, UUID.class), claim.messageId());
            if (active.isEmpty() || !active.getFirst() || tokens.isEmpty() || !claim.token().equals(tokens.getFirst())) return;
            jdbc.update("DELETE FROM chunks WHERE message_id = ?", claim.messageId());
            for (int i = 0; i < parts.size(); i++) {
                jdbc.update("""
                        INSERT INTO chunks(channel_id, message_id, chunk_index, content, embedding, embedding_model, metadata)
                        VALUES (?, ?, ?, ?, CAST(? AS vector), ?, CAST(? AS jsonb))
                        """, source.channelId(), claim.messageId(), i, parts.get(i), vectorLiteral(vectors.get(i)),
                        claim.model(), "{\"provider\":\"cloudflare\",\"dimensions\":1024}");
            }
            jdbc.update("""
                    UPDATE embedding_jobs SET status = 'COMPLETED', claim_token = NULL, locked_until = NULL,
                        last_error = NULL, updated_at = NOW() WHERE message_id = ?
                    """, claim.messageId());
        });
    }

    private void fail(Claim claim, String error, boolean retryable) {
        boolean retry = retryable && claim.attempts() < properties.maxAttempts();
        int delay = Math.min(900, 10 * (1 << (claim.attempts() - 1)));
        jdbc.update("""
                UPDATE embedding_jobs SET status = ?, last_error = ?, next_attempt_at = NOW() + (? * INTERVAL '1 second'),
                    claim_token = NULL, locked_until = NULL, updated_at = NOW()
                WHERE message_id = ? AND claim_token = ?
                """, retry ? "PENDING" : "FAILED", error, delay, claim.messageId(), claim.token());
        log.warn("Embedding job {}: {} ({})", claim.messageId(), error, retry ? "retry scheduled" : "failed");
    }

    private static String vectorLiteral(float[] values) {
        StringJoiner result = new StringJoiner(",", "[", "]");
        for (float value : values) result.add(Float.toString(value));
        return result.toString();
    }

    private record Claim(UUID messageId, String model, int attempts, UUID token) {}
    private record Source(UUID channelId, String content) {}
}
