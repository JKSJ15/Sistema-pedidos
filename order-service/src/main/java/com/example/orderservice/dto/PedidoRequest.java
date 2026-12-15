package com.example.orderservice.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record PedidoRequest(
        @NotEmpty(message = "O pedido deve conter ao menos um item")
        @Size(max = 50, message = "O pedido pode conter no máximo 50 itens")
        List<@Valid ItemPedidoRequest> itens
) {
}
