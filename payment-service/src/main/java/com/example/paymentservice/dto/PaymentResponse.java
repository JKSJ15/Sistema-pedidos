package com.example.paymentservice.dto;

import com.example.paymentservice.domain.Payment;
import com.example.paymentservice.domain.PaymentMethod;
import com.example.paymentservice.domain.PaymentStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        UUID pedidoId,
        BigDecimal valor,
        PaymentMethod metodoPagamento,
        PaymentStatus status,
        String pixTxid,
        String pixCopiaECola,
        String ultimos4Digitos,
        String bandeiraCartao,
        String motivoRecusa,
        LocalDateTime criadoEm,
        LocalDateTime atualizadoEm
) {
    public static PaymentResponse from(Payment p) {
        return new PaymentResponse(p.getId(), p.getPedidoId(), p.getValor(), p.getMetodoPagamento(),
                p.getStatus(), p.getPixTxid(), p.getPixCopiaECola(), p.getUltimos4Digitos(),
                p.getBandeiraCartao(), p.getMotivoRecusa(), p.getCriadoEm(), p.getAtualizadoEm());
    }
}
