package com.example.paymentservice.controller;

import com.example.paymentservice.dto.CardPaymentRequest;
import com.example.paymentservice.dto.PaymentResponse;
import com.example.paymentservice.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @GetMapping("/order/{pedidoId}")
    public PaymentResponse buscarPorPedido(
            @PathVariable UUID pedidoId,
            @AuthenticationPrincipal Jwt jwt) {
        return paymentService.buscarPorPedido(pedidoId, usuarioId(jwt), isAdmin(jwt));
    }

    /** Simula o webhook do banco confirmando o Pix. */
    @PostMapping("/{id}/pix/confirm")
    public PaymentResponse confirmarPix(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return paymentService.confirmarPix(id, usuarioId(jwt), isAdmin(jwt));
    }

    @PostMapping("/{id}/card")
    public PaymentResponse pagarComCartao(
            @PathVariable UUID id,
            @Valid @RequestBody CardPaymentRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return paymentService.pagarComCartao(id, request, usuarioId(jwt), isAdmin(jwt));
    }

    private UUID usuarioId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private boolean isAdmin(Jwt jwt) {
        String role = jwt.getClaimAsString("role");
        return "ROLE_ADMIN".equals(role) || "ADMIN".equals(role);
    }
}