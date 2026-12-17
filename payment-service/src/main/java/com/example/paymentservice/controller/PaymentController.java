package com.example.paymentservice.controller;

import com.example.paymentservice.dto.CardPaymentRequest;
import com.example.paymentservice.dto.PaymentResponse;
import com.example.paymentservice.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @GetMapping("/order/{pedidoId}")
    public PaymentResponse buscarPorPedido(@PathVariable UUID pedidoId) {
        return paymentService.buscarPorPedido(pedidoId);
    }

    /** Simula o webhook do banco confirmando o Pix. */
    @PostMapping("/{id}/pix/confirm")
    public PaymentResponse confirmarPix(@PathVariable UUID id) {
        return paymentService.confirmarPix(id);
    }

    @PostMapping("/{id}/card")
    public PaymentResponse pagarComCartao(@PathVariable UUID id, @Valid @RequestBody CardPaymentRequest request) {
        return paymentService.pagarComCartao(id, request);
    }
}
