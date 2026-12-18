package com.example.orderservice.domain;

import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 100)
    private String nome;

    @Version
    private Long version;

    @Column(nullable = false, unique = true, length = 150)
    private String email;

    /** Hash BCrypt. */
    @Column(nullable = false, length = 100)
    private String senha;

    @Column(nullable = false)
    private int pedidosTotais;

    @Column(nullable = false)
    private int pedidosPendentes;

    @Column(nullable = false)
    private int pedidosPagos;

    @Column(nullable = false)
    private int pedidosCancelados;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;
}
