package com.example.orderservice.dto;

import java.util.UUID;

public record PaymentResultEvent(
        UUID paymentId,
        UUID pedidoId,
        String status,
        String motivoRecusa
) {}
