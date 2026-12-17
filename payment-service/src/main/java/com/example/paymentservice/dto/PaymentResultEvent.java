package com.example.paymentservice.dto;

import java.util.UUID;

/** Evento publicado para o order-service (routing key: payment.completed). */
public record PaymentResultEvent(
        UUID paymentId,
        UUID pedidoId,
        String status,
        String motivoRecusa
) {
}
