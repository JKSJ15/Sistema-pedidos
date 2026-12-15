package com.example.orderservice.config;

import com.example.orderservice.domain.Role;

import java.util.UUID;

/** Principal montado a partir das claims do JWT (sem consulta ao banco por request). */
public record AuthenticatedUser(UUID id, String email, Role role) {
}
