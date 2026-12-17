# payment-service

Microsserviço de pagamentos (**Pix** e **Cartão**) do monorepo `sistema-pedidos`.
Consome o evento `order.created` e publica `payment.completed` na exchange `orders.exchange` via **RabbitMQ**.

## Como rodar

1. Certifique-se de que o `.env` está na raiz do monorepo (`sistema-pedidos/.env`) com `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_PASSWORD` e `RABBITMQ_*`.
2. Suba a infraestrutura (PostgreSQL + RabbitMQ):
   ```bash
   docker compose up -d
   ```
   O console do RabbitMQ fica em `http://localhost:15672` (`guest` / `guest`).
3. Inicie o serviço (porta `8081`):
   ```bash
   mvn spring-boot:run
   ```

## Testar o fluxo

Publique em `orders.exchange` com routing key `order.created` (console do RabbitMQ > Exchanges > `orders.exchange` > Publish message):

```json
{"pedidoId":"11111111-1111-1111-1111-111111111111","usuarioId":"22222222-2222-2222-2222-222222222222","valorTotal":199.90,"metodoPagamento":"PIX"}
```

Depois:
```bash
# Consultar pagamento gerado (traz pixTxid e pixCopiaECola para PIX)
curl localhost:8081/payments/order/11111111-1111-1111-1111-111111111111

# Simular webhook de confirmação do Pix
curl -X POST localhost:8081/payments/<paymentId>/pix/confirm

# Pagar com cartão (aprova normalmente; final 0000 simula recusa)
curl -X POST localhost:8081/payments/<paymentId>/card -H 'Content-Type: application/json' \
  -d '{"numeroCartao":"4111111111111111","nomeTitular":"ANA SILVA","validade":"12/30","cvv":"123"}'
```
