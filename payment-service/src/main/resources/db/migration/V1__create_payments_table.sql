CREATE TABLE IF NOT EXISTS payments (
    id                UUID PRIMARY KEY,
    pedido_id         UUID           NOT NULL UNIQUE,
    usuario_id        UUID           NOT NULL,
    valor             NUMERIC(14, 2) NOT NULL,
    metodo_pagamento  VARCHAR(20)    NOT NULL CHECK (metodo_pagamento IN ('PIX', 'CARTAO_CREDITO', 'CARTAO_DEBITO')),
    status            VARCHAR(30)    NOT NULL CHECK (status IN ('AGUARDANDO_PAGAMENTO', 'APROVADO', 'RECUSADO')),
    pix_txid          VARCHAR(35)    UNIQUE,
    pix_copia_e_cola  VARCHAR(500),
    ultimos4_digitos  VARCHAR(4),
    bandeira_cartao   VARCHAR(30),
    motivo_recusa     VARCHAR(255),
    criado_em         TIMESTAMP      NOT NULL,
    atualizado_em     TIMESTAMP      NOT NULL
);