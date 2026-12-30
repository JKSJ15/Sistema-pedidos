package com.example.orderservice.integration;

import com.example.orderservice.config.RabbitMQConfig;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PedidoFluxoIntegrationTest extends AbstractIntegrationTest {

    private static final String CLIENTE = "cliente@teste.com";

    @Autowired private TopicExchange ordersExchange;

    private Queue espia; // fila temporária, com nome gerado, só para observar order.created

    @BeforeEach
    void criarFilaEspia() {
        jdbc.update("delete from outbox_events");
        espia = new AnonymousQueue();
        amqpAdmin.declareQueue(espia);
        Binding binding = BindingBuilder.bind(espia).to(ordersExchange).with(RabbitMQConfig.ORDER_CREATED_RK);
        amqpAdmin.declareBinding(binding);
    }

    @AfterEach
    void removerFilaEspia() {
        amqpAdmin.deleteQueue(espia.getName());
    }

    @Test
    @DisplayName("registro, login, produto (admin) e POST /orders: 201, baixa de estoque, outbox e order.created")
    void deveCriarPedidoEPublicarEvento() throws Exception {
        String cliente = registrarELogar(CLIENTE);
        UUID produtoId = criarProduto(10);

        MvcResult result = mockMvc.perform(post("/orders")
                        .header(HttpHeaders.AUTHORIZATION, cliente)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(pedido(produtoId, 3))))
                .andExpect(status().isCreated())
                .andExpect(header().exists(HttpHeaders.LOCATION))
                .andReturn();

        JsonNode resposta = corpo(result);
        UUID pedidoId = UUID.fromString(resposta.get("id").asText());
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION)).endsWith("/orders/" + pedidoId);
        assertThat(resposta.get("status").asText()).isEqualTo("PENDENTE");
        assertThat(resposta.get("valorTotal").decimalValue()).isEqualByComparingTo("300.00");
        assertThat(statusPedido(pedidoId)).isEqualTo("PENDENTE");
        assertThat(estoque(produtoId)).isEqualTo(7);
        assertThat(contador("pedidos_totais", CLIENTE)).isEqualTo(1);
        assertThat(contador("pedidos_pendentes", CLIENTE)).isEqualTo(1);

        // Garante que o evento foi gravado no outbox na mesma transação
        Integer noOutbox = jdbc.queryForObject(
                "select count(*) from outbox_events where routing_key = ?",
                Integer.class,
                RabbitMQConfig.ORDER_CREATED_RK
        );
        assertThat(noOutbox).isGreaterThanOrEqualTo(1);

        // Aguarda o OutboxPublisherWorker publicar no RabbitMQ
        Message mensagem = await().atMost(LIMITE)
                .until(() -> rabbitTemplate.receive(espia.getName()), Objects::nonNull);
        JsonNode evento = objectMapper.readTree(mensagem.getBody());
        UUID usuarioId = jdbc.queryForObject("select id from users where email = ?", UUID.class, CLIENTE);
        assertThat(evento.get("pedidoId").asText()).isEqualTo(pedidoId.toString());
        assertThat(evento.get("usuarioId").asText()).isEqualTo(usuarioId.toString());
        assertThat(evento.get("valorTotal").decimalValue()).isEqualByComparingTo("300.00");
        assertThat(evento.get("metodoPagamento").asText()).isEqualTo("PIX");

        // Confirma que o worker marcou o registro como PUBLISHED após o ACK
        await().atMost(LIMITE).untilAsserted(() -> {
            String statusOutbox = jdbc.queryForObject(
                    "select status from outbox_events where routing_key = ? order by created_at desc limit 1",
                    String.class,
                    RabbitMQConfig.ORDER_CREATED_RK
            );
            assertThat(statusOutbox).isEqualTo("PUBLISHED");
        });
    }

    @Test
    @DisplayName("POST /orders: lista de itens vazia ou quantidade <= 0 retorna 400")
    void deveRejeitarPedidoInvalido() throws Exception {
        String cliente = registrarELogar(CLIENTE);

        String bodyListaVazia = """
                {
                    "metodoPagamento": "PIX",
                    "itens": []
                }
                """;

        mockMvc.perform(post("/orders")
                        .header(HttpHeaders.AUTHORIZATION, cliente)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyListaVazia))
                .andExpect(status().isBadRequest());

        String bodyQuantidadeInvalida = """
                {
                    "metodoPagamento": "PIX",
                    "itens": [
                        { "produtoId": "%s", "quantidade": 0 }
                    ]
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(post("/orders")
                        .header(HttpHeaders.AUTHORIZATION, cliente)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bodyQuantidadeInvalida))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /orders/{id}: pedido de outro usuário retorna 404")
    void deveRetornar404AoBuscarPedidoDeOutroUsuario() throws Exception {
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(registrarELogar(CLIENTE), produtoId, 1);
        String outroCliente = registrarELogar("outro@teste.com");

        mockMvc.perform(get("/orders/{id}", pedidoId)
                        .header(HttpHeaders.AUTHORIZATION, outroCliente))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("estoque insuficiente: 409, sem pedido, sem baixa, sem outbox e sem evento")
    void deveRejeitarEstoqueInsuficiente() throws Exception {
        String cliente = registrarELogar(CLIENTE);
        UUID produtoId = criarProduto(2);

        mockMvc.perform(post("/orders")
                        .header(HttpHeaders.AUTHORIZATION, cliente)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(pedido(produtoId, 3))))
                .andExpect(status().isConflict());

        assertThat(estoque(produtoId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from outbox_events", Integer.class)).isZero();
        assertThat(rabbitTemplate.receive(espia.getName())).isNull();
    }

    @Test
    @DisplayName("segurança: 401 sem token e 403 quando ROLE_USER tenta criar produto")
    void deveProtegerRotas() throws Exception {
        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(json(pedido(UUID.randomUUID(), 1))))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/products")
                        .header(HttpHeaders.AUTHORIZATION, registrarELogar(CLIENTE))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nome\":\"X\",\"preco\":1.00,\"quantidadeEstoque\":1}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("cancelamento com 23h: 200, estorna estoque e atualiza contadores")
    void deveCancelarDentroDe24Horas() throws Exception {
        String cliente = registrarELogar(CLIENTE);
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(cliente, produtoId, 4);
        envelhecer(pedidoId, 23);

        mockMvc.perform(patch("/orders/{id}/cancel", pedidoId).header(HttpHeaders.AUTHORIZATION, cliente))
                .andExpect(status().isOk());

        assertThat(statusPedido(pedidoId)).isEqualTo("CANCELADO");
        assertThat(estoque(produtoId)).isEqualTo(10);
        assertThat(contador("pedidos_pendentes", CLIENTE)).isZero();
        assertThat(contador("pedidos_cancelados", CLIENTE)).isEqualTo(1);
    }

    @Test
    @DisplayName("cancelamento com 25h: 409 e nada muda")
    void deveBloquearCancelamentoApos24Horas() throws Exception {
        String cliente = registrarELogar(CLIENTE);
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(cliente, produtoId, 4);
        envelhecer(pedidoId, 25);

        MvcResult result = mockMvc.perform(patch("/orders/{id}/cancel", pedidoId)
                        .header(HttpHeaders.AUTHORIZATION, cliente))
                .andExpect(status().isConflict())
                .andReturn();

        assertThat(corpo(result).get("message").asText())
                .isEqualTo("Pedidos só podem ser cancelados dentro de 24 horas após a criação");
        assertThat(statusPedido(pedidoId)).isEqualTo("PENDENTE");
        assertThat(estoque(produtoId)).isEqualTo(6);
    }

    @Test
    @DisplayName("cancelar duas vezes: a segunda retorna 409 e não estorna de novo")
    void naoDeveEstornarDuasVezes() throws Exception {
        String cliente = registrarELogar(CLIENTE);
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(cliente, produtoId, 4);

        mockMvc.perform(patch("/orders/{id}/cancel", pedidoId).header(HttpHeaders.AUTHORIZATION, cliente))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/orders/{id}/cancel", pedidoId).header(HttpHeaders.AUTHORIZATION, cliente))
                .andExpect(status().isConflict());

        assertThat(estoque(produtoId)).isEqualTo(10);
    }

    @Test
    @DisplayName("usuário não cancela pedido de outro: 404")
    void naoDeveCancelarPedidoAlheio() throws Exception {
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(registrarELogar(CLIENTE), produtoId, 1);

        mockMvc.perform(patch("/orders/{id}/cancel", pedidoId)
                        .header(HttpHeaders.AUTHORIZATION, registrarELogar("outro@teste.com")))
                .andExpect(status().isNotFound());

        assertThat(statusPedido(pedidoId)).isEqualTo("PENDENTE");
    }

    // Deslocamento relativo: não depende do fuso usado para gravar o timestamp
    private void envelhecer(UUID pedidoId, int horas) {
        jdbc.update("update orders set criado_em = criado_em - make_interval(hours => ?) where id = ?",
                horas, pedidoId);
    }
}