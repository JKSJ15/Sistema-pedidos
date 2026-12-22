package com.example.paymentservice.dto;

import java.util.UUID;

public record OrderCancelledEvent(UUID pedidoId) {
}
