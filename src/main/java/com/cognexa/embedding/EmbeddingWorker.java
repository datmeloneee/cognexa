package com.cognexa.embedding;

import com.cognexa.chunking.ChunkingService;
import com.cognexa.document.DocumentTextExtractor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final ChunkingService chunking;
    private final DocumentTextExtractor extractor;

    @Autowired
    public EmbeddingWorker(JdbcTemplate jdbc, PlatformTransactionManager transactions,
            CloudflareEmbeddingClient client, EmbeddingProperties properties,
            ChunkingService chunking, DocumentTextExtractor extractor) {
        this.jdbc = jdbc; this.tx = new TransactionTemplate(transactions);
        this.client = client; this.properties = properties;
        this.chunking = chunking; this.extractor = extractor;
    }

    public EmbeddingWorker(JdbcTemplate jdbc, PlatformTransactionManager transactions,
            CloudflareEmbeddingClient client, EmbeddingProperties properties) {
        this(jdbc, transactions, client, properties, new ChunkingService(), new DocumentTextExtractor());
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
            if (claim.attempts() > properties.maxAttempts()) {
                fail(claim, "LEASE_EXPIRED", false);
                return true;
            }
            Source source = source(claim);
            if (source == null) {
                jdbc.update("DELETE FROM embedding_jobs WHERE id=? AND claim_token=?", claim.id(), claim.token());
                return true;
            }
            if (claim.document()) {
                jdbc.update("""
                        UPDATE documents SET status='PROCESSING',error_message=NULL WHERE id=?
                        AND EXISTS (SELECT 1 FROM embedding_jobs WHERE id=? AND claim_token=?)
                        """, claim.sourceId(), claim.id(), claim.token());
            }
            String text = claim.document() ? extractor.extract(source.mime(), source.bytes()) : source.text();
            List<String> parts = claim.document() ? chunking.chunkDocument(text) : chunking.chunkText(text);
            List<float[]> vectors = new ArrayList<>();
            for (int start = 0; start < parts.size(); start += 20) {
                heartbeat(claim);
                vectors.addAll(client.embed(claim.model(), parts.subList(start, Math.min(parts.size(), start + 20))));
                heartbeat(claim);
            }
            complete(claim, source, parts, vectors);
        } catch (LostClaim ignored) {
            // Another worker owns the lease, or the source was deleted.
        } catch (EmbeddingFailure e) {
            fail(claim, e.getMessage(), e.retryable());
        } catch (RuntimeException e) {
            fail(claim, "EMBEDDING_PROCESSING_ERROR", true);
        }
        return true;
    }

    private Source source(Claim claim) {
        if (claim.document()) {
            var sources = jdbc.query("""
                    SELECT d.channel_id,d.mime_type,c.content FROM documents d
                    JOIN document_contents c ON c.document_id=d.id WHERE d.id=?
                    """, (rs, n) -> new Source(rs.getObject(1, UUID.class), null, rs.getBytes(3), rs.getString(2)), claim.sourceId());
            if (sources.isEmpty()) {
                if (jdbc.queryForObject("SELECT count(*) FROM documents WHERE id=?", Integer.class, claim.sourceId()) > 0)
                    throw new EmbeddingFailure("DOCUMENT_CONTENT_MISSING", false);
                return null;
            }
            return sources.getFirst();
        }
        var sources = jdbc.query("SELECT channel_id,content FROM messages WHERE id=? AND deleted_at IS NULL",
                (rs, n) -> new Source(rs.getObject(1, UUID.class), rs.getString(2), null, null), claim.sourceId());
        return sources.isEmpty() ? null : sources.getFirst();
    }

    private Claim claim() {
        return tx.execute(status -> {
            var claims = jdbc.query("""
                    WITH candidate AS (
                        SELECT id FROM embedding_jobs
                        WHERE (status='PENDING' AND next_attempt_at<=NOW())
                           OR (status='PROCESSING' AND locked_until<NOW())
                        ORDER BY next_attempt_at,id FOR UPDATE SKIP LOCKED LIMIT 1
                    )
                    UPDATE embedding_jobs j SET status='PROCESSING',attempts=attempts+1,
                        claim_token=?,locked_until=NOW()+INTERVAL '2 minutes',updated_at=NOW()
                    FROM candidate c WHERE j.id=c.id
                    RETURNING j.id,j.message_id,j.document_id,j.model,j.attempts,j.claim_token
                    """, (rs, n) -> {
                        UUID document = rs.getObject(3, UUID.class);
                        return new Claim(rs.getObject(1, UUID.class), document == null ? rs.getObject(2, UUID.class) : document,
                                document != null, rs.getString(4), rs.getInt(5), rs.getObject(6, UUID.class));
                    }, UUID.randomUUID());
            return claims.isEmpty() ? null : claims.getFirst();
        });
    }

    private void heartbeat(Claim claim) {
        int changed = jdbc.update("""
                UPDATE embedding_jobs SET locked_until=NOW()+INTERVAL '2 minutes',updated_at=NOW()
                WHERE id=? AND claim_token=? AND status='PROCESSING'
                """, claim.id(), claim.token());
        if (changed == 0) throw new LostClaim();
    }

    private boolean ownsSource(Claim claim) {
        String sql = claim.document() ? "SELECT true FROM documents WHERE id=? FOR UPDATE"
                : "SELECT deleted_at IS NULL FROM messages WHERE id=? FOR UPDATE";
        var active = jdbc.query(sql, (rs, n) -> rs.getBoolean(1), claim.sourceId());
        var tokens = jdbc.query("SELECT claim_token FROM embedding_jobs WHERE id=? FOR UPDATE",
                (rs, n) -> rs.getObject(1, UUID.class), claim.id());
        return !active.isEmpty() && active.getFirst() && !tokens.isEmpty() && claim.token().equals(tokens.getFirst());
    }

    private void complete(Claim claim, Source source, List<String> parts, List<float[]> vectors) {
        tx.executeWithoutResult(status -> {
            if (!ownsSource(claim)) return;
            String column = claim.document() ? "document_id" : "message_id";
            jdbc.update("DELETE FROM chunks WHERE " + column + "=?", claim.sourceId());
            for (int i = 0; i < parts.size(); i++) {
                jdbc.update("INSERT INTO chunks(channel_id," + column + ",chunk_index,content,embedding,embedding_model,metadata) "
                                + "VALUES (?,?,?,?,CAST(? AS vector),?,CAST(? AS jsonb))",
                        source.channelId(), claim.sourceId(), i, parts.get(i), vectorLiteral(vectors.get(i)),
                        claim.model(), "{\"provider\":\"cloudflare\",\"dimensions\":1024}");
            }
            jdbc.update("""
                    UPDATE embedding_jobs SET status='COMPLETED',claim_token=NULL,locked_until=NULL,
                        last_error=NULL,updated_at=NOW() WHERE id=?
                    """, claim.id());
            if (claim.document()) jdbc.update("UPDATE documents SET status='READY',error_message=NULL,processed_at=NOW() WHERE id=?", claim.sourceId());
        });
    }

    private void fail(Claim claim, String error, boolean retryable) {
        boolean retry = retryable && claim.attempts() < properties.maxAttempts();
        int delay = Math.min(900, 10 * (1 << Math.min(10, claim.attempts() - 1)));
        tx.executeWithoutResult(status -> {
            if (!ownsSource(claim)) return;
            jdbc.update("""
                    UPDATE embedding_jobs SET status=?,last_error=?,next_attempt_at=NOW()+(? * INTERVAL '1 second'),
                        claim_token=NULL,locked_until=NULL,updated_at=NOW() WHERE id=?
                    """, retry ? "PENDING" : "FAILED", error, delay, claim.id());
            if (claim.document()) jdbc.update("UPDATE documents SET status=?,error_message=?,processed_at=NULL WHERE id=?",
                    retry ? "UPLOADED" : "FAILED", error, claim.sourceId());
        });
        log.warn("Embedding job {}: {} ({})", claim.id(), error, retry ? "retry scheduled" : "failed");
    }

    private static String vectorLiteral(float[] values) {
        StringJoiner result = new StringJoiner(",", "[", "]");
        for (float value : values) result.add(Float.toString(value));
        return result.toString();
    }
    private static class LostClaim extends RuntimeException {}
    private record Claim(UUID id, UUID sourceId, boolean document, String model, int attempts, UUID token) {}
    private record Source(UUID channelId, String text, byte[] bytes, String mime) {}
}
