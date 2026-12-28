package com.example.paymentservice.domain;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;


@Entity
@Table(name = "pedido_cancelado_tombstones")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PedidoCanceladoTombstone {

    @Id
    @Column(name = "pedido_id")
    private UUID pedidoId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public PedidoCanceladoTombstone(UUID pedidoId) {
        this.pedidoId = pedidoId;
        this.createdAt = Instant.now();
    }
}