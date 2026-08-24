-- Canonical knowledge vectors live in kb_knowledge_chunks. Remove exact duplicates
-- before adding an idempotency constraint used by crawler/reindex writes.
DELETE FROM kb_knowledge_chunks a
USING kb_knowledge_chunks b
WHERE a.id > b.id
  AND a.entity_type = b.entity_type
  AND a.entity_id = b.entity_id
  AND COALESCE(a.source, '') = COALESCE(b.source, '')
  AND a.content_hash = b.content_hash;

CREATE UNIQUE INDEX IF NOT EXISTS uk_kb_chunks_content_identity
    ON kb_knowledge_chunks(entity_type, entity_id, source, content_hash);

-- Keep the legacy 768-dimensional table intact so existing local data remains
-- recoverable. New Spring AI writes use a correctly dimensioned v2 table.
CREATE TABLE IF NOT EXISTS vector_store_v2 (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    content     TEXT NOT NULL,
    metadata    JSONB NOT NULL DEFAULT '{}',
    embedding   vector(1536) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_vector_store_v2_embedding
    ON vector_store_v2 USING hnsw (embedding vector_cosine_ops);
CREATE INDEX IF NOT EXISTS idx_vector_store_v2_metadata_doc_type
    ON vector_store_v2 ((metadata->>'doc_type'));
