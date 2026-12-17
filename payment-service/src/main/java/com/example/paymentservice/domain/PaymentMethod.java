package com.example.paymentservice.domain;

public enum PaymentMethod {
    PIX,
    CARTAO_CREDITO,
    CARTAO_DEBITO;

    public boolean isCartao() {
        return this == CARTAO_CREDITO || this == CARTAO_DEBITO;
    }
}
