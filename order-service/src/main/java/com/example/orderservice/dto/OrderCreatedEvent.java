package com.example.orderservice.dto;

import java.math.BigDecimal;
import java.util.UUID;

public record OrderCreatedEvent(
        UUID pedidoId,
        UUID usuarioId,
        BigDecimal valorTotal,
        String metodoPagamento // "PIX", "CARTAO_CREDITO" ou "CARTAO_DEBITO"
) {}