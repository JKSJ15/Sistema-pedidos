package com.example.orderservice.dto;

import com.example.orderservice.domain.PaymentMethod;
import com.example.orderservice.domain.Pedido;
import com.example.orderservice.domain.StatusPedido;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record PedidoResponse(
        UUID id,
        StatusPedido status,
        BigDecimal valorTotal,
        LocalDateTime criadoEm,
        List<ItemPedidoResponse> itens,
        PaymentMethod metodoPagamento
) {
    public static PedidoResponse from(Pedido p) {
        return new PedidoResponse(
                p.getId(),
                p.getStatus(),
                p.getValorTotal(),
                p.getCriadoEm(),
                p.getItens().stream().map(ItemPedidoResponse::from).toList(),
                p.getPaymentMethod());
    }
}
