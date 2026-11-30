CREATE TABLE embedding_jobs (
    message_id UUID PRIMARY KEY REFERENCES messages(id) ON DELETE CASCADE,
    model VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    locked_until TIMESTAMPTZ,
    claim_token UUID,
    last_error VARCHAR(100),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_embedding_jobs_pending ON embedding_jobs(next_attempt_at)
    WHERE status IN ('PENDING', 'PROCESSING');
