package com.cognexa.embedding;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

/** Participates in MessageService's transaction via the shared DataSource. */
@Service
public class EmbeddingJobs {
    private final JdbcTemplate jdbc;
    private final EmbeddingProperties properties;

    public EmbeddingJobs(JdbcTemplate jdbc, EmbeddingProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public void enqueue(UUID messageId) {
        if (!properties.enabled()) return;
        jdbc.update("INSERT INTO embedding_jobs(message_id, model) VALUES (?, ?) ON CONFLICT (message_id) DO NOTHING",
                messageId, properties.model());
    }

    public void remove(UUID messageId) {
        jdbc.update("DELETE FROM embedding_jobs WHERE message_id = ?", messageId);
        jdbc.update("DELETE FROM chunks WHERE message_id = ?", messageId);
    }

    public void enqueueDocument(UUID documentId) {
        jdbc.update("INSERT INTO embedding_jobs(document_id,model) VALUES (?,?) ON CONFLICT (document_id) DO NOTHING", documentId, properties.model());
    }

    public void retryDocument(UUID documentId) {
        jdbc.update("""
                INSERT INTO embedding_jobs(document_id,model) VALUES (?,?)
                ON CONFLICT (document_id) DO UPDATE SET status='PENDING',attempts=0,next_attempt_at=NOW(),
                    last_error=NULL,claim_token=NULL,locked_until=NULL
                """, documentId, properties.model());
    }
}
