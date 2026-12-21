CREATE TABLE IF NOT EXISTS products (
    id                 UUID           PRIMARY KEY,
    nome               VARCHAR(150)   NOT NULL,
    descricao          VARCHAR(1000),
    preco              NUMERIC(12, 2) NOT NULL,
    quantidade_estoque INTEGER        NOT NULL,
    ativo              BOOLEAN        NOT NULL DEFAULT TRUE
);