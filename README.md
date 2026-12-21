# Sistema de Pedidos (Microsserviços + RabbitMQ)
![CI](https://github.com/JKSJ15/Sistema-pedidos/actions/workflows/ci.yml/badge.svg)

Sistema distribuído de pedidos, catálogo de produtos e pagamentos desenvolvido em **Java 21**, **Spring Boot 3.3**, **PostgreSQL** e **RabbitMQ**.

O projeto é estruturado como um **monorepo** contendo dois microsserviços desacoplados que se comunicam de forma assíncrona orientada a eventos:

* **`order-service`** (porta `8080`): Autenticação JWT, catálogo de produtos, criação/cancelamento de pedidos e resumo de pedidos do usuário.

* **`payment-service`** (porta `8081`): Processamento de pagamentos via **Pix** e **Cartão** (crédito/débito), validação de segurança e publicação do resultado de volta para a fila.

## 🏗️ Arquitetura e Fluxo

Os dois serviços não se chamam diretamente por HTTP: toda a comunicação entre eles acontece via **RabbitMQ**.

```mermaid
flowchart LR
    C[Cliente] -->|1. POST /orders| O[order-service]
    O -->|order.created| R((RabbitMQ))
    R -->|consome| P[payment-service]
    C -->|2. Pagar Pix ou Cartão| P
    P -->|payment.completed| R
    R -->|atualiza status| O
```

**Passo a passo resumido:**

1. **Pedido criado:** o cliente faz `POST /orders` no `order-service`, que reserva o estoque e envia o evento `order.created` para o RabbitMQ.
2. **Pagamento gerado:** o `payment-service` consome esse evento automaticamente e cria o pagamento com status `AGUARDANDO_PAGAMENTO`.
3. **Pagamento realizado:** o cliente consulta o pagamento e confirma o **Pix** ou envia os dados do **Cartão** diretamente ao `payment-service`.
4. **Pedido atualizado:** o `payment-service` envia o resultado (`payment.completed`) de volta para o RabbitMQ, e o `order-service` muda o pedido para `PAGO` (ou `CANCELADO` com estorno de estoque, se recusado).

## ✨ Funcionalidades e Regras de Negócio

### `order-service`

* **Autenticação & Sessão Stateless (JWT):**

  * Cadastro (`POST /auth/register`) com hash BCrypt.

  * Login (`POST /auth/login`) retornando `accessToken` + `refreshToken`.

  * Renovação (`POST /auth/refresh`) com **rotação atômica de Refresh Token** (uso único).

  * Logout individual (`POST /auth/logout`) e global (`POST /auth/logout-all`).

  * Limpeza agendada diária de refresh tokens expirados.

* **Perfil com Resumo de Pedidos (`GET /auth/me`):**

  * Além dos dados do usuário autenticado, retorna os contadores de pedidos **totais**, **pendentes**, **pagos** e **cancelados**.

* **Catálogo de Produtos:**

  * Listagem paginada (`GET /products`) e busca por ID (`GET /products/{id}`) públicas para produtos ativos.

  * Criação (`POST /products`), atualização (`PUT /products/{id}`) e exclusão lógica (`DELETE /products/{id}`) restritas a `ROLE_ADMIN`.

* **Pedidos:**

  * Criação (`POST /orders`) com escolha de método de pagamento (`PIX`, `CARTAO_CREDITO` ou `CARTAO_DEBITO`), consolidação de itens repetidos, **lock pessimista** (`SELECT ... FOR UPDATE`) para evitar *overselling* e cálculo do total no servidor.

  * Listagem paginada (`GET /orders`) e detalhe (`GET /orders/{id}`).

  * **Cancelamento com janela de 24h** (`PATCH /orders/{id}/cancel`): pedidos só podem ser cancelados em até **24 horas** após a criação, com estorno automático do estoque.

  * Atualização automática de status ao consumir `payment.completed` (`APROVADO` → `PAGO`; `RECUSADO` → `CANCELADO` com estorno de estoque).

### `payment-service`

* **Métodos de Pagamento:**

  * **Pix:** geração de `pixTxid` e payload `pixCopiaECola` simulado seguindo a estrutura TLV do BR Code com cálculo real de CRC16.

  * **Cartão (Crédito e Débito):** tratados sob o **mesmo meio de pagamento** (`POST /payments/{id}/card`), validando bandeira, algoritmo de Luhn e validade (`MM/YY`). Cartões terminando em `0000` simulam recusa pela operadora.

* **Segurança de Dados (PCI):**

  * Dados sensíveis de cartão **nunca trafegam pelo RabbitMQ**.

  * Número completo (PAN) e CVV **nunca são persistidos** no banco — apenas `ultimos4Digitos` e `bandeiraCartao`.

* **Resiliência e Idempotência:**

  * `pedidoId` único na tabela `payments` (evita cobranças duplicadas em reentregas).

  * `retry` automático (3 tentativas) + **Dead Letter Queue (`payment.order-created.dlq`)** para mensagens inválidas.

  * Publicação de `payment.completed` garantida apenas após o commit da transação no banco.

## 🛠️ Stack Tecnológica

* **Linguagem & Framework:** Java 21, Spring Boot 3.3

* **Segurança:** Spring Security, JWT (`java-jwt`), BCrypt

* **Persistência:** Spring Data JPA, Hibernate, PostgreSQL 16

* **Mensageria:** RabbitMQ 3.13 Management, Spring AMQP, Jackson JSON

* **Infraestrutura:** Docker & Docker Compose

* **Testes:** JUnit 5

## 📂 Estrutura do Monorepo

```
sistema-pedidos/
├── order-service/        # API de autenticação, produtos e pedidos (porta 8080)
├── payment-service/      # API de pagamentos Pix e Cartão (porta 8081)
├── docker-compose.yml    # PostgreSQL + RabbitMQ
├── .env.example          # Modelo de variáveis de ambiente
└── README.md

```

## 🚀 Como Rodar o Projeto

### 1. Configurar variáveis de ambiente

Na raiz do monorepo (`sistema-pedidos/`), crie o arquivo `.env` a partir do `.env.example` (ajuste `JWT_SECRET` com pelo menos 32 caracteres, credenciais do PostgreSQL e RabbitMQ).

### 2. Subir a infraestrutura (PostgreSQL + RabbitMQ)

```
docker compose up -d

```

* **PostgreSQL:** `localhost:5433`

* **RabbitMQ (AMQP):** `localhost:5672`

* **RabbitMQ (Painel Web):** `http://localhost:15672` (`guest` / `guest`)

### 3. Iniciar os dois microsserviços

Em dois terminais separados:

```
# Terminal 1 - order-service (porta 8080)
cd order-service
mvn spring-boot:run

```

```
# Terminal 2 - payment-service (porta 8081)
cd payment-service
mvn spring-boot:run

```

## 🧠 Decisões de Arquitetura

1. **Comunicação assíncrona via RabbitMQ:** desacopla a criação do pedido do processamento financeiro, permitindo resiliência a falhas e escalabilidade independente.

2. **Idempotência ponta a ponta:** evita cobranças duplicadas (`pedidoId` único em `payments`) e estornos duplicados no `order-service` (checagem de status `PENDENTE`).

3. **Lock pessimista (`FOR UPDATE`):** garante consistência de estoque em requisições simultâneas e impede aprovações duplicadas de pagamento.

4. **Segurança no trânsito de cartão:** os dígitos do cartão são enviados diretamente ao `payment-service` via REST e nunca trafegam pela fila.

## 🗺️ Próximos Passos (Roadmap)

* Migrations versionadas com **Flyway** (`ddl-auto: validate`).

* Documentação interativa com **Swagger / OpenAPI**.

* **Testes unitários** (Mockito) nos services e **CI com GitHub Actions**.

* Cache com **Redis** no catálogo de produtos.
