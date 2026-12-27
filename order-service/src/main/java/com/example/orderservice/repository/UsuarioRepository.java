package com.example.orderservice.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.orderservice.domain.Usuario;

public interface UsuarioRepository extends JpaRepository<Usuario, UUID> {

    Optional<Usuario> findByEmail(String email);

    boolean existsByEmail(String email);

    @Modifying
    @Query("""
        UPDATE Usuario u
        SET u.pedidosPendentes = u.pedidosPendentes - 1,
            u.pedidosPagos = u.pedidosPagos + 1
        WHERE u.id = :id
    """)
    void registrarPagamento(@Param("id") UUID id);

    @Modifying
    @Query("""
        UPDATE Usuario u
        SET u.pedidosPendentes = u.pedidosPendentes - 1,
            u.pedidosCancelados = u.pedidosCancelados + 1
        WHERE u.id = :id
    """)
    void registrarCancelamento(@Param("id") UUID id);

    @Modifying
    @Query("""
        UPDATE Usuario u
        SET u.pedidosTotais = u.pedidosTotais + 1,
            u.pedidosPendentes = u.pedidosPendentes + 1
        WHERE u.id = :id
    """)
    void registrarCriacao(@Param("id") UUID id);
}
