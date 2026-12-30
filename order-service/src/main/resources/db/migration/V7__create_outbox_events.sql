CREATE TABLE outbox_events (
    id UUID PRIMARY KEY,
    exchange VARCHAR(100) NOT NULL,
    routing_key VARCHAR(100) NOT NULL,
    payload TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INT NOT NULL DEFAULT 0,
    last_error TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    published_at TIMESTAMP WITH TIME ZONE
);

-- Índice parcial para o worker achar eventos pendentes rápido sem varrer os já publicados
CREATE INDEX idx_outbox_pending ON outbox_events (created_at)
WHERE status = 'PENDING';