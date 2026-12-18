package com.example.orderservice.dto;

import com.example.orderservice.domain.Role;
import com.example.orderservice.domain.Usuario;

import java.util.UUID;

public record UsuarioResponse(UUID id, String nome, String email, int pedidosTotais, int pedidosPendentes, int pedidosPagos, int pedidosCancelados, Role role) {

    public static UsuarioResponse from(Usuario u) {
        return new UsuarioResponse(u.getId(), u.getNome(), u.getEmail(), u.getPedidosTotais(), u.getPedidosPendentes(), u.getPedidosPagos(), u.getPedidosCancelados(), u.getRole());
    }
}
