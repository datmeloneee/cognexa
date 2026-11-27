CREATE TABLE ai_requests (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id),
    channel_id UUID NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
    question TEXT NOT NULL,
    answer TEXT,
    model VARCHAR(100) NOT NULL,
    input_tokens INTEGER NOT NULL DEFAULT 0 CHECK (input_tokens >= 0),
    output_tokens INTEGER NOT NULL DEFAULT 0 CHECK (output_tokens >= 0),
    reserved_tokens INTEGER NOT NULL DEFAULT 0 CHECK (reserved_tokens >= 0),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    latency_ms INTEGER CHECK (latency_ms >= 0),
    error_message TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    completed_at TIMESTAMPTZ,
    UNIQUE (id, channel_id)
);

CREATE TABLE ai_request_sources (
    request_id UUID NOT NULL,
    chunk_id UUID NOT NULL,
    channel_id UUID NOT NULL,
    similarity DOUBLE PRECISION,
    rank INTEGER NOT NULL CHECK (rank > 0),
    PRIMARY KEY (request_id, chunk_id),
    FOREIGN KEY (request_id, channel_id)
        REFERENCES ai_requests(id, channel_id) ON DELETE CASCADE,
    FOREIGN KEY (chunk_id, channel_id)
        REFERENCES chunks(id, channel_id) ON DELETE CASCADE,
    UNIQUE (request_id, rank)
);
