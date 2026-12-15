package com.example.orderservice.repository;

import com.example.orderservice.domain.Pedido;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PedidoRepository extends JpaRepository<Pedido, UUID> {

    Page<Pedido> findByUsuarioId(UUID usuarioId, Pageable pageable);

    Optional<Pedido> findByIdAndUsuarioId(UUID id, UUID usuarioId);
}
