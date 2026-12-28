package com.example.paymentservice.integration;

import com.example.paymentservice.dto.OrderCreatedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

class OrderCreatedConsumoIntegrationTest extends AbstractIntegrationTest {

    @Test
    @DisplayName("contexto sobe com Flyway V1-V2 e schema validado pelo Hibernate")
    void deveSubirContextoComMigration() {
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history_payments where success and type = 'SQL' order by installed_rank",
                String.class))
                .containsExactly("1", "2", "3");
    }

    @Test
    @DisplayName("order.created PIX: cria pagamento AGUARDANDO_PAGAMENTO com dados Pix")
    void deveCriarPagamentoPix() {
        UUID id = criarPagamento(UUID.randomUUID(), "PIX");

        assertThat(coluna("status", id)).isEqualTo("AGUARDANDO_PAGAMENTO");
        assertThat(coluna("metodo_pagamento", id)).isEqualTo("PIX");
        assertThat(coluna("pix_txid", id)).hasSize(32);
        assertThat(coluna("pix_copia_e_cola", id)).contains("150.00");
        assertThat(jdbc.queryForObject("select valor from payments where id = ?", BigDecimal.class, id))
                .isEqualByComparingTo("150.00");
    }

    @Test
    @DisplayName("order.created duplicado: um único pagamento e nada na DLQ")
    void deveSerIdempotente() {
        UUID pedidoId = UUID.randomUUID();
        OrderCreatedEvent evento = evento(pedidoId, "PIX");

        publicarPedido(evento);
        publicarPedido(evento);
        criarPagamento(UUID.randomUUID(), "PIX"); // sentinela: a fila é consumida em ordem

        assertThat(jdbc.queryForObject("select count(*) from payments where pedido_id = ?", Integer.class, pedidoId))
                .isEqualTo(1);
        assertThat(rabbitTemplate.receive(messaging.orderCreatedDlq())).isNull();
    }

    @Test
    @DisplayName("o banco garante pedido_id único")
    void deveImpedirPedidoIdDuplicadoNoBanco() {
        UUID id = criarPagamento(UUID.randomUUID(), "PIX");

        assertThatThrownBy(() -> jdbc.update("""
                insert into payments (id, pedido_id, usuario_id, valor, metodo_pagamento, status,
                                      criado_em, atualizado_em)
                select ?, pedido_id, usuario_id, valor, metodo_pagamento, status, criado_em, atualizado_em
                from payments where id = ?
                """, UUID.randomUUID(), id))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    @DisplayName("método de pagamento desconhecido: vai para a DLQ sem criar pagamento")
    void deveEnviarMetodoInvalidoParaDlq() {
        publicarPedido(evento(UUID.randomUUID(), "BOLETO"));

        await().atMost(LIMITE)
                .until(() -> rabbitTemplate.receive(messaging.orderCreatedDlq()), Objects::nonNull);
        assertThat(payments.count()).isZero();
    }
}
