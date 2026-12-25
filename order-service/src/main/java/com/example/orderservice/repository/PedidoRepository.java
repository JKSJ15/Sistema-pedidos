package com.example.orderservice.repository;

import com.example.orderservice.domain.Pedido;

import io.lettuce.core.dynamic.annotation.Param;
import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface PedidoRepository extends JpaRepository<Pedido, UUID> {

    Page<Pedido> findByUsuarioId(UUID usuarioId, Pageable pageable);

    Optional<Pedido> findByIdAndUsuarioId(UUID id, UUID usuarioId);
    
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pedido p WHERE p.id = :id AND p.usuarioId = :usuarioId")
    Optional<Pedido> findByIdAndUsuarioIdForUpdate(
            @Param("id") UUID id,
            @Param("usuarioId") UUID usuarioId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Pedido p WHERE p.id = :id")
    Optional<Pedido> findByIdForUpdate(@Param("id") UUID id);
}

