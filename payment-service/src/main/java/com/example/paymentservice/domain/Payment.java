package com.example.paymentservice.domain;

import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** unique = idempotência: um único pagamento por pedido. */
    @Column(nullable = false, unique = true)
    private UUID pedidoId;

    @Column(nullable = false)
    private UUID usuarioId;

    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal valor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod metodoPagamento;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private PaymentStatus status;

    // ---- Pix ----
    @Column(unique = true, length = 35)
    private String pixTxid;

    @Column(name = "pix_copia_e_cola", length = 500)
    private String pixCopiaECola;

    // ---- Cartão (NUNCA persistir número completo nem CVV) ----
    @Column(name = "ultimos4_digitos", length = 4)
    private String ultimos4Digitos;

    @Column(name = "bandeira_cartao", length = 30)
    private String bandeiraCartao;

    @Column(name = "motivo_recusa", length = 255)
    private String motivoRecusa;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private LocalDateTime atualizadoEm;

    @PrePersist
    void aoCriar() {
        LocalDateTime agora = LocalDateTime.now();
        criadoEm = agora;
        atualizadoEm = agora;
    }

    @PreUpdate
    void aoAtualizar() {
        atualizadoEm = LocalDateTime.now();
    }
}
