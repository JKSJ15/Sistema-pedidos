package com.example.orderservice.dto;

import com.example.orderservice.domain.Role;
import com.example.orderservice.domain.Usuario;

import java.util.UUID;

public record UsuarioResponse(UUID id, String nome, String email, Role role) {

    public static UsuarioResponse from(Usuario u) {
        return new UsuarioResponse(u.getId(), u.getNome(), u.getEmail(), u.getRole());
    }
}
