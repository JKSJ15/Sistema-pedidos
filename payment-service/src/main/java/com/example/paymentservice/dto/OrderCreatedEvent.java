package com.example.paymentservice.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Evento recebido do order-service (routing key: order.created). */
public record OrderCreatedEvent(
        UUID pedidoId,
        UUID usuarioId,
        BigDecimal valorTotal,
        String metodoPagamento
) {
}
