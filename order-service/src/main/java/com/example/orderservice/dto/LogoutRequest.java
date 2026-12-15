package com.example.orderservice.dto;

import jakarta.validation.constraints.NotBlank;

public record LogoutRequest(
        @NotBlank(message = "O refreshToken é obrigatório") String refreshToken
) {
}
