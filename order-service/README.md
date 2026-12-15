# order-service (Etapa 1)

API REST síncrona desenvolvida com **Java 21**, **Spring Boot 3.3**, **Spring Security + JWT (`java-jwt`)**, **Spring Data JPA** e **PostgreSQL**.

## Funcionalidades Implementadas

- **Autenticação & Sessão Stateless:**
  - Cadastro de usuários (`POST /auth/register`) com hash BCrypt.
  - Login (`POST /auth/login`) retornando `accessToken` + `refreshToken`.
  - Renovação de sessão (`POST /auth/refresh`) com **rotação atômica de Refresh Token** (uso único).
  - Logout individual (`POST /auth/logout`) e global (`POST /auth/logout-all`).
  - Consulta do usuário autenticado (`GET /auth/me`).
  - Limpeza agendada diária de refresh tokens expirados.
- **Catálogo de Produtos:**
  - Listagem paginada (`GET /products`) e busca por ID (`GET /products/{id}`) públicas para produtos ativos.
  - Criação (`POST /products`), atualização (`PUT /products/{id}`) e exclusão lógica (`DELETE /products/{id}`) restritas a `ROLE_ADMIN`.
- **Pedidos:**
  - Criação (`POST /orders`) com consolidação de itens repetidos, lock pessimista (`SELECT ... FOR UPDATE`) para evitar *overselling* e cálculo do total no servidor.
  - Listagem paginada (`GET /orders`), detalhe (`GET /orders/{id}`) e cancelamento com estorno automático de estoque (`PATCH /orders/{id}/cancel`).

## Como rodar

```bash
cp .env.example .env            # ajuste os valores (JWT_SECRET >= 32 chars)
docker compose up -d            # sobe o PostgreSQL
set -a; source .env; set +a     # exporta as variáveis para o shell
./mvnw spring-boot:run          # ou mvn spring-boot:run
```

## Exemplos de Uso (`curl`)

```bash
# 1. Registrar e fazer login
curl -X POST localhost:8080/auth/register -H 'Content-Type: application/json' \
  -d '{"nome":"Ana","email":"ana@example.com","senha":"senha12345"}'

curl -X POST localhost:8080/auth/login -H 'Content-Type: application/json' \
  -d '{"email":"ana@example.com","senha":"senha12345"}'

# 2. Renovar Access Token via Refresh Token (rotação automática)
curl -X POST localhost:8080/auth/refresh -H 'Content-Type: application/json' \
  -d '{"refreshToken":"<refreshToken>"}'

# 3. Logout (revoga o refresh token atual)
curl -X POST localhost:8080/auth/logout -H 'Content-Type: application/json' \
  -d '{"refreshToken":"<refreshToken>"}'

# 4. Perfil do usuário autenticado
curl localhost:8080/auth/me -H "Authorization: Bearer $TOKEN"

# 5. Criar produto (login com ADMIN_EMAIL / ADMIN_PASSWORD)
curl -X POST localhost:8080/products -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"nome":"Teclado","descricao":"Mecânico","preco":199.90,"quantidadeEstoque":50}'

# 6. Criar, listar e cancelar pedido
curl -X POST localhost:8080/orders -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"itens":[{"produtoId":"<uuid>","quantidade":2}]}'

curl localhost:8080/orders -H "Authorization: Bearer $TOKEN"

curl -X PATCH localhost:8080/orders/<pedidoId>/cancel -H "Authorization: Bearer $TOKEN"
```
