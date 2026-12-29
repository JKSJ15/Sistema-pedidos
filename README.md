# Sistema de Pedidos (Microsserviços + RabbitMQ)
![CI](https://github.com/JKSJ15/Sistema-pedidos/actions/workflows/ci.yml/badge.svg)

Sistema distribuído de pedidos, catálogo de produtos e pagamentos desenvolvido em **Java 21**, **Spring Boot 3.3**, **PostgreSQL**, **RabbitMQ** e **Redis**.

📖 **Swagger:** [order-service](http://localhost:8080/swagger-ui.html) · [payment-service](http://localhost:8081/swagger-ui.html) *(desabilitado por padrão; defina `SWAGGER_ENABLED=true` no `.env` para ativar com o projeto rodando)*.

O projeto é estruturado como um **monorepo** contendo dois microsserviços desacoplados que se comunicam de forma assíncrona orientada a eventos:

- **`order-service`** (porta `8080`): Autenticação JWT com rate limit, catálogo de produtos, criação/cancelamento de pedidos e resumo de pedidos do usuário.
- **`payment-service`** (porta `8081`): Processamento de pagamentos via **Pix** e **Cartão** (crédito/débito), validação JWT (assinatura + `issuer`) com controle de acesso por dono/`ADMIN` e publicação do resultado de volta para a fila.

## 🏗️ Arquitetura e Fluxo

Os dois serviços não se chamam diretamente por HTTP: toda a comunicação entre eles acontece via **RabbitMQ**.

```mermaid
flowchart LR
    C[Cliente] -->|1. POST /orders| O[order-service]
    O -->|order.created / order.cancelled| R((RabbitMQ))
    R -->|consome| P[payment-service]
    C -->|"2. Pagar Pix ou Cartão (JWT)"| P
    P -->|payment.completed| R
    R -->|atualiza status| O
    O <-->|cache do catálogo / rate limit| X[(Redis)]
```

**Passo a passo resumido:**

1. **Pedido criado:** o cliente faz `POST /orders` no `order-service`, que reserva o estoque com lock pessimista ordenado e publica o evento `order.created` **após o commit da transação** (`@TransactionalEventListener(AFTER_COMMIT)`).
2. **Pagamento gerado:** o `payment-service` consome esse evento automaticamente e cria o pagamento com status `AGUARDANDO_PAGAMENTO` (ou ignora caso já exista um *tombstone* de cancelamento antecipado).
3. **Cancelamento sincronizado:** se o pedido for cancelado no `order-service`, o evento `order.cancelled` é publicado após o commit e o `payment-service` muda o pagamento para `CANCELADO`, bloqueando tentativas futuras (`409 Conflict`). Se `order.cancelled` chegar antes de `order.created`, um **tombstone** é registrado para descartar o evento atrasado.
4. **Pagamento realizado:** o cliente consulta o pagamento e confirma o **Pix** ou envia os dados do **Cartão** diretamente ao `payment-service` (autenticado com o mesmo `JWT_SECRET` e `JWT_ISSUER` do `order-service`).
5. **Pedido atualizado:** o `payment-service` envia o resultado (`payment.completed`) de volta para o RabbitMQ após o commit, e o `order-service` muda o pedido para `PAGO` (ou `CANCELADO` com estorno de estoque, se recusado).

## ✨ Funcionalidades e Regras de Negócio

### `order-service`

- **Autenticação & Sessão Stateless (JWT):**
  - Cadastro (`POST /auth/register`) com hash BCrypt.
  - Login (`POST /auth/login`) retornando `accessToken` + `refreshToken`.
  - **Rate limit** nos endpoints de autenticação para mitigação de força bruta.
  - Renovação (`POST /auth/refresh`) com **rotação atômica de Refresh Token** (uso único).
  - **Armazenamento seguro de refresh tokens:** apenas o **hash** do token é persistido no banco de dados.
  - Logout individual (`POST /auth/logout`) e global (`POST /auth/logout-all`).
  - Limpeza agendada diária de refresh tokens expirados.
- **Perfil com Resumo de Pedidos (`GET /auth/me`):**
  - Além dos dados do usuário autenticado, retorna os contadores de pedidos **totais**, **pendentes**, **pagos** e **cancelados** (atualizados de forma atômica).
- **Catálogo de Produtos:**
  - Leituras cacheadas no **Redis**, invalidadas quando o produto ou o estoque mudam ([detalhes](docs/API.md#cache-redis)).
  - Listagem paginada (`GET /products`) e busca por ID (`GET /products/{id}`) públicas para produtos ativos.
  - Criação (`POST /products`), atualização (`PUT /products/{id}`) e exclusão lógica (`DELETE /products/{id}`) restritas a `ROLE_ADMIN`.
- **Pedidos:**
  - Criação (`POST /orders`) com escolha de método de pagamento (`PIX`, `CARTAO_CREDITO` ou `CARTAO_DEBITO`), consolidação de itens repetidos, **lock pessimista** (`SELECT ... FOR UPDATE`) com **ordenação determinística dos IDs dos produtos** (evita *overselling* e *deadlocks*), updates atômicos e cálculo do total no servidor.
  - Listagem paginada (`GET /orders`) e detalhe (`GET /orders/{id}`).
  - **Cancelamento com janela de 24h** (`PATCH /orders/{id}/cancel`): pedidos só podem ser cancelados em até **24 horas** após a criação, com estorno automático do estoque e publicação de `order.cancelled` após o commit.
  - Publicação transacional (`AFTER_COMMIT`) via `OrderEventPublisher` para `order.created` e `order.cancelled`.
  - Atualização automática de status ao consumir `payment.completed` (`APROVADO` → `PAGO`; `RECUSADO` → `CANCELADO` com estorno de estoque), com `retry` (3 tentativas) e **Dead Letter Queue (`order.payment-completed.dlq`)**.

### `payment-service`

- **Segurança & Autenticação (JWT):**
  - Endpoints `/payments/**` protegidos via Spring Security + **OAuth2 Resource Server** (`NimbusJwtDecoder` com `HS256` usando o mesmo `JWT_SECRET` do `order-service`).
  - **Validação de `issuer` (`JWT_ISSUER`)** nos access tokens, alinhada entre `order-service`, `payment-service` e `docker-compose.yml`.
  - Validação de **propriedade** (`usuarioId` do `sub` do token) ou papel `ADMIN` em todas as consultas e confirmações de pagamento (`404 Not Found` para pagamentos de terceiros).
- **Métodos de Pagamento:**
  - **Pix:** geração de `pixTxid` e payload `pixCopiaECola` simulado seguindo a estrutura TLV do BR Code com cálculo real de CRC16.
  - **Cartão (Crédito e Débito):** tratados sob o **mesmo meio de pagamento** (`POST /payments/{id}/card`), validando bandeira, algoritmo de Luhn e validade (`MM/YY`). Cartões terminando em `0000` simulam recusa pela operadora.
- **Segurança de Dados (PCI):**
  - Dados sensíveis de cartão **nunca trafegam pelo RabbitMQ**.
  - Número completo (PAN) e CVV **nunca são persistidos** no banco — apenas `ultimos4Digitos` e `bandeiraCartao`.
- **Resiliência e Idempotência:**
  - `pedidoId` único na tabela `payments` (evita cobranças duplicadas em reentregas).
  - **Padrão Tombstone:** gerencia o consumo fora de ordem de mensagens de cancelamento (`order.cancelled`) e criação (`order.created`) via RabbitMQ, impedindo que um `order.created` atrasado recrie um pagamento já cancelado.
  - Status `CANCELADO` suportado via migration Flyway **`V2__add_cancelado_status.sql`** e sincronizado pelo `OrderCancelledListener`.
  - `retry` automático (3 tentativas) + **Dead Letter Queue (`payment.order-created.dlq`)** para mensagens inválidas.
  - Publicação de `payment.completed` garantida apenas após o commit da transação no banco.

## 🛠️ Stack Tecnológica

- **Cache & Rate Limit:** Redis 7, Spring Cache, Spring Data Redis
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
├── docker-compose.yml    # PostgreSQL + RabbitMQ + Redis + order-service + payment-service
├── .env.example          # Modelo de variáveis de ambiente (sem fallbacks de senha)
└── README.md
```

## 🚀 Como Rodar o Projeto

### 1. Configurar variáveis de ambiente

Na raiz do monorepo (`sistema-pedidos/`), crie o arquivo `.env` a partir do `.env.example` e preencha **todas** as variáveis obrigatórias. Por segurança, o projeto **não utiliza fallbacks de senhas** (como `guest`/`guest`) — a aplicação e o Docker Compose falham rapidamente caso credenciais obrigatórias não estejam definidas.

Certifique-se de configurar:
- `JWT_SECRET` (mínimo 32 caracteres — o mesmo segredo nos dois serviços) e `JWT_ISSUER` (alinhado entre os serviços).
- Credenciais do **PostgreSQL** (`DB_USER`, `DB_PASSWORD`) e do **RabbitMQ** (`RABBITMQ_USER`, `RABBITMQ_PASS`).
- `SWAGGER_ENABLED=true` (opcional — por padrão fica `false`).

```bash
cp .env.example .env
```

### 2. Subir tudo com Docker Compose

Para subir o PostgreSQL, RabbitMQ, Redis e os dois microsserviços em containers separados:

```bash
docker compose up --build -d
```

- **`order-service`:** `http://localhost:8080`
- **`payment-service`:** `http://localhost:8081`
- **PostgreSQL:** `localhost:5433`
- **Redis:** `localhost:6379`
- **RabbitMQ (Painel Web):** `http://localhost:15672` *(use as credenciais `RABBITMQ_USER` / `RABBITMQ_PASS` definidas no `.env`)*

## 🧪 Testes e CI

O projeto possui **testes unitários** (JUnit 5 + Mockito + AssertJ) e **testes de integração** com **Testcontainers** (PostgreSQL 16, RabbitMQ e Redis reais) e **Awaitility**, cobrindo:

- Fluxos completos de API (`200`, `201`, `400`, `401`, `403`, `404`, `409`, `429`).
- Autenticação JWT, rate limit, rotação/hash/expiração/revogação de refresh token, validação de `issuer` e propriedade entre usuários.
- Consumo assíncrono de `order.created`, `order.cancelled` e `payment.completed`, incluindo idempotência, **Tombstone** para mensagens fora de ordem e envio para DLQ.
- **Locks pessimistas e concorrência:** ordenação de IDs de produtos, updates atômicos (`PedidoServiceTest`) e disputa real no PostgreSQL (`ExecutorService` + `CountDownLatch`) para última unidade de estoque, dupla confirmação de Pix e cancelamento simultâneo com aprovação.
- Configuração isolada de testes (`application-test`) com propriedades JWT no `payment-service` para execução estável no CI.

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
4. **Idempotência e Tombstone ponta a ponta:** evita cobranças duplicadas (`pedidoId` único em `payments`), estornos duplicados no `order-service` e recriação de pagamentos quando `order.cancelled` chega antes de `order.created`.
5. **Lock pessimista (`FOR UPDATE`) com ordenação de IDs:** garante consistência de estoque em requisições simultâneas, evita *deadlocks* e impede aprovações duplicadas de pagamento.
6. **Segurança *fail-fast* e distribuída:** sem fallbacks de senha na configuração, Swagger desabilitado por padrão, rate limit em `/auth/**`, refresh tokens salvos apenas como hash, JWT stateless validado com `JWT_SECRET` e `JWT_ISSUER` nos dois serviços, e dados de cartão enviados diretamente ao `payment-service` via REST (nunca trafegam pela fila).
7. **Migrations isoladas com Flyway:** cada serviço gerencia sua própria tabela de histórico (`flyway_schema_history_orders` e `flyway_schema_history_payments`) com `ddl-auto: validate`, garantindo evolução segura do schema sem conflitos.