package com.example.paymentservice.integration;

import com.example.paymentservice.dto.CardPaymentRequest;
import com.example.paymentservice.dto.OrderCancelledEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PaymentApiIntegrationTest extends AbstractIntegrationTest {

    private static final String CVV = "987";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TopicExchange ordersExchange;

    private Queue espia; // fila temporária para observar payment.completed

    @BeforeEach
    void criarFilaEspia() {
        espia = new AnonymousQueue();
        amqpAdmin.declareQueue(espia);
        amqpAdmin.declareBinding(BindingBuilder.bind(espia).to(ordersExchange)
                .with(messaging.paymentCompletedRoutingKey()));
    }

    @AfterEach
    void removerFilaEspia() {
        amqpAdmin.deleteQueue(espia.getName());
    }

    @Test
    @DisplayName("segurança: 401 sem token e 404 para pagamento de outro usuário")
    void deveProtegerRotas() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        UUID id = criarPagamento(pedidoId, USUARIO_ID, "PIX");

        mockMvc.perform(get("/payments/order/{pedidoId}", pedidoId))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/payments/order/{pedidoId}", pedidoId)
                        .with(jwtUsuario(OUTRO_USUARIO_ID)))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/payments/{id}/pix/confirm", id)
                        .with(jwtUsuario(OUTRO_USUARIO_ID)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("GET /payments/order/{pedidoId}: 200 para existente e 404 para inexistente")
    void deveBuscarPorPedido() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        UUID id = criarPagamento(pedidoId, "PIX");

        JsonNode corpo = corpo(mockMvc.perform(get("/payments/order/{pedidoId}", pedidoId)
                        .with(jwtUsuario(USUARIO_ID)))
                .andExpect(status().isOk()));
        assertThat(corpo.get("id").asText()).isEqualTo(id.toString());
        assertThat(corpo.get("status").asText()).isEqualTo("AGUARDANDO_PAGAMENTO");

        mockMvc.perform(get("/payments/order/{pedidoId}", UUID.randomUUID())
                        .with(jwtUsuario(USUARIO_ID)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /payments/{id}/pix/confirm: aprova, publica evento e rejeita repetição")
    void deveConfirmarPix() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        UUID id = criarPagamento(pedidoId, "PIX");

        mockMvc.perform(post("/payments/{id}/pix/confirm", id)
                        .with(jwtUsuario(USUARIO_ID)))
                .andExpect(status().isOk());

        assertThat(coluna("status", id)).isEqualTo("APROVADO");
        JsonNode evento = proximoEvento();
        assertThat(evento.get("paymentId").asText()).isEqualTo(id.toString());
        assertThat(evento.get("pedidoId").asText()).isEqualTo(pedidoId.toString());
        assertThat(evento.get("status").asText()).isEqualTo("APROVADO");

        mockMvc.perform(post("/payments/{id}/pix/confirm", id)
                        .with(jwtUsuario(USUARIO_ID)))
                .andExpect(status().isConflict());
        assertThat(rabbitTemplate.receive(espia.getName())).isNull();
    }

    @Test
    @DisplayName("concorrência: duas confirmações de Pix simultâneas -> exatamente 1 recebe 200 e 1 recebe 409")
    void deveConfirmarPixApenasUmaVezEmConcorrencia() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        UUID id = criarPagamento(pedidoId, USUARIO_ID, "PIX");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch pronto = new CountDownLatch(2);
        CountDownLatch largada = new CountDownLatch(1);

        Callable<Integer> confirmar = () -> {
            pronto.countDown();
            largada.await();
            return mockMvc.perform(post("/payments/{id}/pix/confirm", id)
                            .with(jwtUsuario(USUARIO_ID)))
                    .andReturn().getResponse().getStatus();
        };

        Future<Integer> r1 = pool.submit(confirmar);
        Future<Integer> r2 = pool.submit(confirmar);

        pronto.await();
        largada.countDown();

        List<Integer> status = List.of(r1.get(), r2.get());
        pool.shutdown();

        assertThat(status).containsExactlyInAnyOrder(200, 409);
        assertThat(coluna("status", id)).isEqualTo("APROVADO");
    }

    @Test
    @DisplayName("order.cancelled muda pagamento AGUARDANDO_PAGAMENTO para CANCELADO e bloqueia confirmação")
    void deveCancelarPagamentoEBloquearNovasTentativas() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        UUID id = criarPagamento(pedidoId, USUARIO_ID, "PIX");

        rabbitTemplate.convertAndSend(
                messaging.exchange(),
                "order.cancelled",
                new OrderCancelledEvent(pedidoId)
        );

        await().atMost(LIMITE)
                .untilAsserted(() -> assertThat(coluna("status", id)).isEqualTo("CANCELADO"));

        mockMvc.perform(post("/payments/{id}/pix/confirm", id)
                        .with(jwtUsuario(USUARIO_ID)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("cartão válido: APROVADO, persistindo só bandeira e últimos 4 dígitos")
    void deveAprovarCartaoSemPersistirDadosSensiveis() throws Exception {
        String numero = "4111111111111111";
        UUID id = criarPagamento(UUID.randomUUID(), "CARTAO_CREDITO");

        JsonNode corpo = corpo(pagar(id, numero).andExpect(status().isOk()));

        assertThat(corpo.get("status").asText()).isEqualTo("APROVADO");
        assertThat(corpo.toString()).doesNotContain(numero);
        assertThat(coluna("ultimos4_digitos", id)).isEqualTo("1111");
        assertThat(coluna("bandeira_cartao", id)).isEqualTo("Visa");
        assertSemDadosSensiveis(id, numero);
        assertThat(proximoEvento().toString()).contains("APROVADO").doesNotContain(numero).doesNotContain(CVV);
    }

    @Test
    @DisplayName("cartão final 0000: RECUSADO com motivo, sem persistir número ou CVV")
    void deveRecusarCartaoFinal0000() throws Exception {
        String numero = "4000000000000000";
        UUID id = criarPagamento(UUID.randomUUID(), "CARTAO_DEBITO");

        JsonNode corpo = corpo(pagar(id, numero).andExpect(status().isOk()));

        assertThat(corpo.get("status").asText()).isEqualTo("RECUSADO");
        assertThat(coluna("status", id)).isEqualTo("RECUSADO");
        assertThat(coluna("motivo_recusa", id)).isEqualTo("Cartão recusado pela operadora");
        assertSemDadosSensiveis(id, numero);
        JsonNode evento = proximoEvento();
        assertThat(evento.get("status").asText()).isEqualTo("RECUSADO");
        assertThat(evento.get("motivoRecusa").asText()).isEqualTo("Cartão recusado pela operadora");
    }

    @Test
    @DisplayName("cartão em pagamento PIX: 409 e nada muda")
    void deveRejeitarCartaoEmPagamentoPix() throws Exception {
        UUID id = criarPagamento(UUID.randomUUID(), "PIX");

        pagar(id, "4111111111111111").andExpect(status().isConflict());

        assertThat(coluna("status", id)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    private ResultActions pagar(UUID id, String numero) throws Exception {
        String validade = YearMonth.now().plusYears(2).format(DateTimeFormatter.ofPattern("MM/yy"));
        return mockMvc.perform(post("/payments/{id}/card", id)
                .with(jwtUsuario(USUARIO_ID))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new CardPaymentRequest(numero, "CLIENTE TESTE", validade, CVV))));
    }

    private void assertSemDadosSensiveis(UUID id, String numero) {
        Map<String, Object> linha = jdbc.queryForMap("select * from payments where id = ?", id);
        // Falha se surgir uma coluna nova (ex.: número ou CVV)
        assertThat(linha.keySet()).containsExactlyInAnyOrder(
                "id", "pedido_id", "usuario_id", "valor", "metodo_pagamento", "status", "pix_txid",
                "pix_copia_e_cola", "ultimos4_digitos", "bandeira_cartao", "motivo_recusa",
                "criado_em", "atualizado_em");
        assertThat(linha.values()).filteredOn(Objects::nonNull)
                .allSatisfy(valor -> assertThat(valor.toString()).doesNotContain(numero).isNotEqualTo(CVV));
    }

    private JsonNode proximoEvento() throws IOException {
        Message mensagem = await().atMost(LIMITE)
                .until(() -> rabbitTemplate.receive(espia.getName()), Objects::nonNull);
        return objectMapper.readTree(mensagem.getBody());
    }

    private JsonNode corpo(ResultActions resultado) throws IOException {
        return objectMapper.readTree(
                resultado.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
    @Test
    @DisplayName("segurança: JWT com assinatura falsa/adulterada retorna 401")
    void deveRejeitarJwtComAssinaturaFalsa() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        criarPagamento(pedidoId, USUARIO_ID, "PIX");

        mockMvc.perform(get("/payments/order/{pedidoId}", pedidoId)
                        .header("Authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjMifQ.assinatura_invalida"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("POST /payments/{id}/card: payload inválido retorna 400")
    void deveRejeitarCartaoComPayloadInvalido() throws Exception {
        UUID id = criarPagamento(UUID.randomUUID(), USUARIO_ID, "CARTAO_CREDITO");

        String bodyInvalido = """
                {
                    "numeroCartao": "",
                    "nomeTitular": "",
                    "validade": "99/99",
                    "cvv": "1"
                }
                """;

        mockMvc.perform(post("/payments/{id}/card", id)
                        .with(jwtUsuario(USUARIO_ID))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyInvalido))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("order.cancelled para pagamento inexistente: ignora sem lançar erro")
    void deveIgnorarCancelamentoDePagamentoInexistente() {
        rabbitTemplate.convertAndSend(
                messaging.exchange(),
                "order.cancelled",
                new OrderCancelledEvent(UUID.randomUUID())
        );

        // Cria um pagamento depois só como sentinela para garantir que a fila foi processada
        UUID id = criarPagamento(UUID.randomUUID(), USUARIO_ID, "PIX");
        assertThat(coluna("status", id)).isEqualTo("AGUARDANDO_PAGAMENTO");
    }

    @Test
    @DisplayName("order.cancelled para pagamento já APROVADO: mantém APROVADO")
    void naoDeveCancelarPagamentoJaAprovado() throws Exception {
        UUID pedidoId = UUID.randomUUID();
        UUID id = criarPagamento(pedidoId, USUARIO_ID, "PIX");

        mockMvc.perform(post("/payments/{id}/pix/confirm", id)
                        .with(jwtUsuario(USUARIO_ID)))
                .andExpect(status().isOk());
        assertThat(coluna("status", id)).isEqualTo("APROVADO");

        rabbitTemplate.convertAndSend(
                messaging.exchange(),
                "order.cancelled",
                new OrderCancelledEvent(pedidoId)
        );

        // Sentinela para aguardar o consumo do evento
        criarPagamento(UUID.randomUUID(), USUARIO_ID, "PIX");
        assertThat(coluna("status", id)).isEqualTo("APROVADO");
    }
}