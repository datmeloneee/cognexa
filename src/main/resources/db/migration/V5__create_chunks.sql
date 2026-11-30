-- Confirm the embedding model dimension before the first migration.
CREATE TABLE chunks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    channel_id UUID NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
    document_id UUID,
    message_id UUID,
    chunk_index INTEGER NOT NULL DEFAULT 0 CHECK (chunk_index >= 0),
    content TEXT NOT NULL,
    embedding VECTOR(1024) NOT NULL,
    embedding_model VARCHAR(100) NOT NULL,
    token_count INTEGER CHECK (token_count >= 0),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CHECK (num_nonnulls(document_id, message_id) = 1),
    FOREIGN KEY (document_id, channel_id)
        REFERENCES documents(id, channel_id) ON DELETE CASCADE,
    FOREIGN KEY (message_id, channel_id)
        REFERENCES messages(id, channel_id) ON DELETE CASCADE,
    UNIQUE (document_id, chunk_index),
    UNIQUE (message_id, chunk_index),
    UNIQUE (id, channel_id)
);
