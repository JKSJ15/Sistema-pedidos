# Sistema de Pedidos (Microsserviços + RabbitMQ)
![CI](https://github.com/JKSJ15/Sistema-pedidos/actions/workflows/ci.yml/badge.svg)

Sistema distribuído de pedidos, catálogo de produtos e pagamentos desenvolvido em **Java 21**, **Spring Boot 3.3**, **PostgreSQL** e **RabbitMQ**.

O projeto é estruturado como um **monorepo** contendo dois microsserviços desacoplados que se comunicam de forma assíncrona orientada a eventos:

- **`order-service`** (porta `8080`): Autenticação JWT, catálogo de produtos, criação/cancelamento de pedidos e resumo de pedidos do usuário.
- **`payment-service`** (porta `8081`): Processamento de pagamentos via **Pix** e **Cartão** (crédito/débito), validação JWT com controle de acesso por dono/`ADMIN` e publicação do resultado de volta para a fila.

## 🏗️ Arquitetura e Fluxo

Os dois serviços não se chamam diretamente por HTTP: toda a comunicação entre eles acontece via **RabbitMQ**.

```mermaid
flowchart LR
    C[Cliente] -->|1. POST /orders| O[order-service]
    O -->|order.created / order.cancelled| R((RabbitMQ))
    R -->|consome| P[payment-service]
    C -->|2. Pagar Pix ou Cartão (JWT)| P
    P -->|payment.completed| R
    R -->|atualiza status| O
```

**Passo a passo resumido:**

1. **Pedido criado:** o cliente faz `POST /orders` no `order-service`, que reserva o estoque e publica o evento `order.created` **após o commit da transação** (`@TransactionalEventListener(AFTER_COMMIT)`).
2. **Pagamento gerado:** o `payment-service` consome esse evento automaticamente e cria o pagamento com status `AGUARDANDO_PAGAMENTO`.
3. **Cancelamento sincronizado:** se o pedido for cancelado no `order-service`, o evento `order.cancelled` é publicado após o commit e o `payment-service` muda o pagamento para `CANCELADO`, bloqueando tentativas futuras de pagamento (`409 Conflict`).
4. **Pagamento realizado:** o cliente consulta o pagamento e confirma o **Pix** ou envia os dados do **Cartão** diretamente ao `payment-service` (autenticado com o mesmo `JWT_SECRET` do `order-service`).
5. **Pedido atualizado:** o `payment-service` envia o resultado (`payment.completed`) de volta para o RabbitMQ após o commit, e o `order-service` muda o pedido para `PAGO` (ou `CANCELADO` com estorno de estoque, se recusado).

## ✨ Funcionalidades e Regras de Negócio

### `order-service`

- **Autenticação & Sessão Stateless (JWT):**
  - Cadastro (`POST /auth/register`) com hash BCrypt.
  - Login (`POST /auth/login`) retornando `accessToken` + `refreshToken`.
  - Renovação (`POST /auth/refresh`) com **rotação atômica de Refresh Token** (uso único).
  - Logout individual (`POST /auth/logout`) e global (`POST /auth/logout-all`).
  - Limpeza agendada diária de refresh tokens expirados.
- **Perfil com Resumo de Pedidos (`GET /auth/me`):**
  - Além dos dados do usuário autenticado, retorna os contadores de pedidos **totais**, **pendentes**, **pagos** e **cancelados**.
- **Catálogo de Produtos:**
  - Listagem paginada (`GET /products`) e busca por ID (`GET /products/{id}`) públicas para produtos ativos.
  - Criação (`POST /products`), atualização (`PUT /products/{id}`) e exclusão lógica (`DELETE /products/{id}`) restritas a `ROLE_ADMIN`.
- **Pedidos:**
  - Criação (`POST /orders`) com escolha de método de pagamento (`PIX`, `CARTAO_CREDITO` ou `CARTAO_DEBITO`), consolidação de itens repetidos, **lock pessimista** (`SELECT ... FOR UPDATE`) para evitar *overselling* e cálculo do total no servidor.
  - Listagem paginada (`GET /orders`) e detalhe (`GET /orders/{id}`).
  - **Cancelamento com janela de 24h** (`PATCH /orders/{id}/cancel`): pedidos só podem ser cancelados em até **24 horas** após a criação, com estorno automático do estoque e publicação de `order.cancelled` após o commit.
  - Publicação transacional (`AFTER_COMMIT`) via `OrderEventPublisher` para `order.created` e `order.cancelled`.
  - Atualização automática de status ao consumir `payment.completed` (`APROVADO` → `PAGO`; `RECUSADO` → `CANCELADO` com estorno de estoque), com `retry` (3 tentativas) e **Dead Letter Queue (`order.payment-completed.dlq`)**.

### `payment-service`

- **Segurança & Autenticação (JWT):**
  - Endpoints `/payments/**` protegidos via Spring Security + **OAuth2 Resource Server** (`NimbusJwtDecoder` com `HS256` usando o mesmo `JWT_SECRET` do `order-service`).
  - Validação de **propriedade** (`usuarioId` do `sub` do token) ou papel `ADMIN` em todas as consultas e confirmações de pagamento (`404 Not Found` para pagamentos de terceiros).
- **Métodos de Pagamento:**
  - **Pix:** geração de `pixTxid` e payload `pixCopiaECola` simulado seguindo a estrutura TLV do BR Code com cálculo real de CRC16.
  - **Cartão (Crédito e Débito):** tratados sob o **mesmo meio de pagamento** (`POST /payments/{id}/card`), validando bandeira, algoritmo de Luhn e validade (`MM/YY`). Cartões terminando em `0000` simulam recusa pela operadora.
- **Segurança de Dados (PCI):**
  - Dados sensíveis de cartão **nunca trafegam pelo RabbitMQ**.
  - Número completo (PAN) e CVV **nunca são persistidos** no banco — apenas `ultimos4Digitos` e `bandeiraCartao`.
- **Resiliência e Idempotência:**
  - `pedidoId` único na tabela `payments` (evita cobranças duplicadas em reentregas).
  - Status `CANCELADO` suportado via migration Flyway **`V2__add_cancelado_status.sql`** e sincronizado pelo `OrderCancelledListener`.
  - `retry` automático (3 tentativas) + **Dead Letter Queue (`payment.order-created.dlq`)** para mensagens inválidas.
  - Publicação de `payment.completed` garantida apenas após o commit da transação no banco.

## 🛠️ Stack Tecnológica

- **Linguagem & Framework:** Java 21, Spring Boot 3.3
- **Segurança:** Spring Security, OAuth2 Resource Server, JWT (`java-jwt` / `NimbusJwtDecoder`), BCrypt
- **Persistência & Migrations:** Spring Data JPA, Hibernate (`ddl-auto: validate`), PostgreSQL 16, **Flyway**
- **Mensageria:** RabbitMQ 3.13 Management, Spring AMQP, Jackson JSON
- **Infraestrutura & CI/CD:** Docker (multi-stage build), Docker Compose, **GitHub Actions**
- **Testes:** JUnit 5, Mockito, AssertJ, **Testcontainers** (PostgreSQL + RabbitMQ), Awaitility

## 📂 Estrutura do Monorepo

```text
sistema-pedidos/
├── .github/
│   └── workflows/
│       └── ci.yml        # Pipeline CI (testes + build Docker em paralelo)
├── order-service/        # API de autenticação, produtos e pedidos (porta 8080)
│   ├── Dockerfile
│   └── src/
├── payment-service/      # API de pagamentos Pix e Cartão (porta 8081)
│   ├── Dockerfile
│   └── src/
├── docker-compose.yml    # PostgreSQL + RabbitMQ + order-service + payment-service
├── .env.example          # Modelo de variáveis de ambiente
└── README.md
```

## 🚀 Como Rodar o Projeto

### 1. Configurar variáveis de ambiente

Na raiz do monorepo (`sistema-pedidos/`), crie o arquivo `.env` a partir do `.env.example` (ajuste `JWT_SECRET` com pelo menos 32 caracteres — o mesmo segredo é usado pelos dois serviços — além das credenciais do PostgreSQL e RabbitMQ).

### 2. Subir tudo com Docker Compose (Recomendado)

Para subir o PostgreSQL, RabbitMQ e os dois microsserviços em containers separados:

```bash
docker compose up --build -d
```

- **`order-service`:** `http://localhost:8080`
- **`payment-service`:** `http://localhost:8081`
- **PostgreSQL:** `localhost:5433`
- **RabbitMQ (Painel Web):** `http://localhost:15672` (`guest` / `guest`)

### 3. Ou rodar os serviços localmente via Maven

Se preferir rodar pela IDE/terminal usando apenas a infraestrutura no Docker:

```bash
docker compose up -d postgres rabbitmq
```

Em dois terminais separados:

```bash
# Terminal 1 - order-service (porta 8080)
cd order-service
mvn spring-boot:run
```

```bash
# Terminal 2 - payment-service (porta 8081)
cd payment-service
mvn spring-boot:run
```

## 🧪 Testes e CI

O projeto possui **testes unitários** (JUnit 5 + Mockito) e **testes de integração** com **Testcontainers** (PostgreSQL 16 + RabbitMQ reais) e **Awaitility**, cobrindo:

- Fluxos completos de API (`200`, `201`, `400`, `401`, `403`, `404`, `409`).
- Autenticação JWT, rotação/expiração/revogação de refresh token e validação de propriedade entre usuários.
- Consumo assíncrono de `order.created`, `order.cancelled` e `payment.completed`, incluindo idempotência e envio para DLQ.
- **Concorrência real no PostgreSQL** (`ExecutorService` + `CountDownLatch`): disputa pela última unidade de estoque, dupla confirmação de Pix e cancelamento simultâneo com aprovação.

O pipeline de **CI no GitHub Actions** executa os testes e valida o build das imagens Docker em paralelo a cada `push` ou `pull request`.

Para rodar os testes localmente (necessário Docker ativo para os testes com Testcontainers):

```bash
# order-service
cd order-service && mvn test

# payment-service
cd payment-service && mvn test
```

## 🧠 Decisões de Arquitetura

1. **Comunicação assíncrona via RabbitMQ:** desacopla a criação do pedido do processamento financeiro, permitindo resiliência a falhas e escalabilidade independente.
2. **Publicação transacional (`AFTER_COMMIT`):** evita que o broker receba eventos de pedidos ou pagamentos cuja transação sofreu rollback no PostgreSQL.
3. **Dead Letter Queues (DLQ) e Retry:** tanto `order-service` (`order.payment-completed.dlq`) quanto `payment-service` (`payment.order-created.dlq`) evitam loops infinitos de mensagens problemáticas.
4. **Idempotência ponta a ponta:** evita cobranças duplicadas (`pedidoId` único em `payments`) e estornos duplicados no `order-service` (checagem de status `PENDENTE`).
5. **Lock pessimista (`FOR UPDATE`):** garante consistência de estoque em requisições simultâneas e impede aprovações duplicadas de pagamento.
6. **Segurança distribuída e de dados:** JWT stateless validado nos dois serviços com segredo compartilhado, checagem de dono/`ADMIN` e dados de cartão enviados diretamente ao `payment-service` via REST (nunca trafegam pela fila).
7. **Migrations isoladas com Flyway:** cada serviço gerencia sua própria tabela de histórico (`flyway_schema_history_orders` e `flyway_schema_history_payments`) com `ddl-auto: validate`, garantindo evolução segura do schema sem conflitos.

## 🗺️ Próximos Passos (Roadmap)

- Documentação interativa com **Swagger / OpenAPI**.
- Cache com **Redis** no catálogo de produtos.