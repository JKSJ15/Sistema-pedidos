CREATE TABLE IF NOT EXISTS refresh_tokens (
    id         UUID        PRIMARY KEY,
    token      VARCHAR(36) NOT NULL UNIQUE,
    usuario_id UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    expira_em  TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_usuario ON refresh_tokens (usuario_id);