CREATE TABLE IF NOT EXISTS users (
    id                 UUID         PRIMARY KEY,
    nome               VARCHAR(100) NOT NULL,
    version            BIGINT,
    email              VARCHAR(150) NOT NULL UNIQUE,
    senha              VARCHAR(100) NOT NULL,
    pedidos_totais     INTEGER      NOT NULL,
    pedidos_pendentes  INTEGER      NOT NULL,
    pedidos_pagos      INTEGER      NOT NULL,
    pedidos_cancelados INTEGER      NOT NULL,
    role               VARCHAR(20)  NOT NULL CHECK (role IN ('ROLE_USER', 'ROLE_ADMIN'))
);