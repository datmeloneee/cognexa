ALTER TABLE ai_requests ALTER COLUMN channel_id DROP NOT NULL;
ALTER TABLE ai_requests ADD COLUMN community_id UUID REFERENCES communities(id) ON DELETE CASCADE;
UPDATE ai_requests r SET community_id = c.community_id FROM channels c WHERE c.id = r.channel_id;
ALTER TABLE ai_requests ADD COLUMN scope_type VARCHAR(20) NOT NULL DEFAULT 'CHANNEL'
    CHECK (scope_type IN ('CHANNEL','THREAD','COMMUNITY'));
ALTER TABLE ai_requests ADD COLUMN scope_id UUID;
UPDATE ai_requests SET scope_id=channel_id;
ALTER TABLE ai_requests ALTER COLUMN scope_id SET NOT NULL;
ALTER TABLE ai_requests ADD COLUMN outcome VARCHAR(40);
ALTER TABLE ai_requests ADD COLUMN estimated_input_tokens INTEGER NOT NULL DEFAULT 0;
ALTER TABLE ai_requests ADD COLUMN usage_reported BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE ai_request_sources DROP CONSTRAINT ai_request_sources_request_id_channel_id_fkey;
ALTER TABLE ai_request_sources DROP CONSTRAINT ai_request_sources_chunk_id_channel_id_fkey;
ALTER TABLE ai_request_sources DROP CONSTRAINT ai_request_sources_pkey;
ALTER TABLE ai_request_sources ALTER COLUMN chunk_id DROP NOT NULL;
ALTER TABLE ai_request_sources ADD COLUMN source_label VARCHAR(16);
UPDATE ai_request_sources SET source_label='S' || rank;
ALTER TABLE ai_request_sources ALTER COLUMN source_label SET NOT NULL;
ALTER TABLE ai_request_sources ADD PRIMARY KEY(request_id,source_label);
ALTER TABLE ai_request_sources ADD FOREIGN KEY(request_id) REFERENCES ai_requests(id) ON DELETE CASCADE;
ALTER TABLE ai_request_sources ADD FOREIGN KEY(chunk_id) REFERENCES chunks(id) ON DELETE SET NULL;
ALTER TABLE ai_request_sources ADD COLUMN context_text TEXT NOT NULL DEFAULT '';
ALTER TABLE ai_request_sources ADD COLUMN content_hash VARCHAR(64) NOT NULL DEFAULT '';
ALTER TABLE ai_request_sources ADD COLUMN cited BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_ai_requests_owner_date ON ai_requests(user_id,created_at DESC);
