-- Application-owned session schema for PostgreSQL/Neon.
-- Gold serving tables are owned by the DE sync boundary and are not touched here.
CREATE TABLE IF NOT EXISTS app_sessions (
    id TEXT PRIMARY KEY,
    token_hash TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 0,
    messages JSONB NOT NULL,
    requirements JSONB NOT NULL,
    lease_id TEXT,
    busy_until DOUBLE PRECISION,
    created_at DOUBLE PRECISION NOT NULL,
    subject_id TEXT  -- nullable, set at session creation from Web BE
);

CREATE TABLE IF NOT EXISTS app_turns (
    id BIGSERIAL PRIMARY KEY,
    session_id TEXT NOT NULL REFERENCES app_sessions(id) ON DELETE CASCADE,
    request_id TEXT NOT NULL,
    query TEXT NOT NULL,
    result JSONB NOT NULL,
    created_at DOUBLE PRECISION NOT NULL,
    UNIQUE(session_id, request_id)
);

CREATE INDEX IF NOT EXISTS app_turns_session_cursor_idx
    ON app_turns(session_id, id);
