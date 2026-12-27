package com.example.orderservice.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.orderservice.domain.Pedido;

import jakarta.persistence.LockModeType;

public interface PedidoRepository extends JpaRepository<Pedido, UUID> {

    Page<Pedido> findByUsuarioId(UUID usuarioId, Pageable pageable);

    Optional<Pedido> findByIdAndUsuarioId(UUID id, UUID usuarioId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pedido p WHERE p.id = :id ORDER BY p.id")
    Optional<Pedido> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pedido p WHERE p.id = :id and p.usuario.id = :usuarioId ORDER BY p.id")
    Optional<Pedido> findByIdAndUsuarioIdForUpdate(@Param("id") UUID id, @Param("usuarioId") UUID usuarioId);
}
