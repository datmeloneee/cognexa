CREATE INDEX idx_members_user ON community_members(user_id);
CREATE INDEX idx_communities_creator ON communities(created_by);
CREATE INDEX idx_channels_creator ON channels(created_by);
CREATE INDEX idx_messages_channel_date ON messages(channel_id, created_at DESC);
CREATE INDEX idx_messages_author ON messages(author_id);
CREATE INDEX idx_messages_reply ON messages(reply_to_id, channel_id);
CREATE INDEX idx_documents_channel ON documents(channel_id);
CREATE INDEX idx_documents_uploader ON documents(uploaded_by);
CREATE INDEX idx_chunks_channel ON chunks(channel_id);
CREATE INDEX idx_ai_requests_user_date ON ai_requests(user_id, created_at DESC);
CREATE INDEX idx_ai_requests_channel ON ai_requests(channel_id);
CREATE INDEX idx_ai_request_sources_chunk ON ai_request_sources(chunk_id);
CREATE INDEX idx_audit_logs_user_date ON audit_logs(user_id, created_at DESC);

-- Approximate cosine nearest-neighbor search; requires pgvector >= 0.5.0.
CREATE INDEX idx_chunks_embedding ON chunks USING hnsw (embedding vector_cosine_ops);
