-- True once the running index job has stored the snapshot's chunks. Keyword (Text) search needs only the chunks, not the
-- embeddings that are made afterwards, so it can open at this point instead of when the whole job has finished.
-- Reset to false whenever a new job is queued; completed indexes are searchable by their status.
ALTER TABLE snapshot_index ADD COLUMN chunks_ready boolean NOT NULL DEFAULT false;
