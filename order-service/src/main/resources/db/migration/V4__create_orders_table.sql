CREATE TABLE IF NOT EXISTS orders (
    id             UUID           PRIMARY KEY,
    usuario_id     UUID           NOT NULL REFERENCES users (id),
    valor_total    NUMERIC(14, 2) NOT NULL,
    status         VARCHAR(20)    NOT NULL CHECK (status IN ('PENDENTE', 'PAGO', 'CANCELADO')),
    payment_method VARCHAR(20)    NOT NULL CHECK (payment_method IN ('PIX', 'CARTAO_CREDITO', 'CARTAO_DEBITO')),
    criado_em      TIMESTAMP      NOT NULL
);