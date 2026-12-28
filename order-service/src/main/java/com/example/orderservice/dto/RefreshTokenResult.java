package com.example.orderservice.dto;

import com.example.orderservice.domain.RefreshToken;

public record RefreshTokenResult(String rawToken, RefreshToken entity) {}
