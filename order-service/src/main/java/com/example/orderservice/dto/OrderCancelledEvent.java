package com.example.orderservice.dto;

import java.util.UUID;

public record OrderCancelledEvent(UUID pedidoId) {
}
