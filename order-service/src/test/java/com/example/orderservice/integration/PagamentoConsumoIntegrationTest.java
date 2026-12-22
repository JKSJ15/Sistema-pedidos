package com.example.orderservice.integration;

import com.example.orderservice.config.RabbitMQConfig;
import com.example.orderservice.dto.PaymentResultEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class PagamentoConsumoIntegrationTest extends AbstractIntegrationTest {

    private static final String CLIENTE = "cliente@teste.com";

    @Test
    @DisplayName("payment.completed APROVADO (com __TypeId__ do payment-service): pedido vira PAGO")
    void deveMarcarPedidoComoPago() throws Exception {
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(registrarELogar(CLIENTE), produtoId, 3);

        publicar(pedidoId, "APROVADO", null);

        await().atMost(LIMITE).untilAsserted(() -> assertThat(statusPedido(pedidoId)).isEqualTo("PAGO"));
        assertThat(estoque(produtoId)).isEqualTo(7);
        assertThat(contador("pedidos_pendentes", CLIENTE)).isZero();
        assertThat(contador("pedidos_pagos", CLIENTE)).isEqualTo(1);
    }

    @Test
    @DisplayName("payment.completed RECUSADO: cancela, estorna uma única vez mesmo com reentrega")
    void deveCancelarEEstornarUmaVez() throws Exception {
        String cliente = registrarELogar(CLIENTE);
        UUID produtoId = criarProduto(10);
        UUID pedidoId = criarPedido(cliente, produtoId, 3);
        UUID sentinela = criarPedido(cliente, produtoId, 1); // estoque: 6

        publicar(pedidoId, "RECUSADO", "Cartão recusado pela operadora");
        publicar(pedidoId, "RECUSADO", "Cartão recusado pela operadora");
        publicar(sentinela, "APROVADO", null);

        // Um consumidor, fila FIFO: quando a sentinela for PAGO, a duplicata já foi processada
        await().atMost(LIMITE).untilAsserted(() -> assertThat(statusPedido(sentinela)).isEqualTo("PAGO"));
        assertThat(statusPedido(pedidoId)).isEqualTo("CANCELADO");
        assertThat(estoque(produtoId)).isEqualTo(9);
        assertThat(contador("pedidos_cancelados", CLIENTE)).isEqualTo(1);
    }

    @Test
    @DisplayName("payment.completed de pedido inexistente: vai para a DLQ após tentativas")
    void deveEnviarPaymentCompletedInexistenteParaDlq() {
        publicar(UUID.randomUUID(), "APROVADO", null);

        await().atMost(LIMITE)
                .until(() -> rabbitTemplate.receive(RabbitMQConfig.PAYMENT_COMPLETED_DLQ), Objects::nonNull);
    }

    private void publicar(UUID pedidoId, String statusPagamento, String motivo) {
        rabbitTemplate.convertAndSend(
                RabbitMQConfig.EXCHANGE,
                RabbitMQConfig.PAYMENT_COMPLETED_RK,
                new PaymentResultEvent(UUID.randomUUID(), pedidoId, statusPagamento, motivo),
                mensagem -> {
                    mensagem.getMessageProperties()
                            .setHeader("__TypeId__", "com.example.paymentservice.dto.PaymentResultEvent");
                    return mensagem;
                });
    }
}