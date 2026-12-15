package com.example.orderservice.exception;

public class InsufficientStockException extends RuntimeException {
    public InsufficientStockException(String produtoNome, int disponivel, int solicitado) {
        super("Estoque insuficiente para '%s': disponível %d, solicitado %d"
                .formatted(produtoNome, disponivel, solicitado));
    }
}
