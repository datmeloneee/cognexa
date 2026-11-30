CREATE TABLE document_contents (
    document_id UUID PRIMARY KEY REFERENCES documents(id) ON DELETE CASCADE,
    content BYTEA NOT NULL
);

ALTER TABLE embedding_jobs DROP CONSTRAINT embedding_jobs_pkey;
ALTER TABLE embedding_jobs ALTER COLUMN message_id DROP NOT NULL;
ALTER TABLE embedding_jobs ADD COLUMN id UUID NOT NULL DEFAULT gen_random_uuid();
ALTER TABLE embedding_jobs ADD PRIMARY KEY (id);
ALTER TABLE embedding_jobs ADD UNIQUE (message_id);
ALTER TABLE embedding_jobs ADD COLUMN document_id UUID UNIQUE REFERENCES documents(id) ON DELETE CASCADE;
ALTER TABLE embedding_jobs ADD CONSTRAINT embedding_job_source CHECK (num_nonnulls(message_id, document_id) = 1);
