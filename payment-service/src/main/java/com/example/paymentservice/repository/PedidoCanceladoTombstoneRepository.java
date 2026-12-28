package com.example.paymentservice.repository;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.example.paymentservice.domain.PedidoCanceladoTombstone;

public interface PedidoCanceladoTombstoneRepository extends JpaRepository<PedidoCanceladoTombstone, UUID> {

    @Modifying
    @Query("DELETE FROM PedidoCanceladoTombstone t WHERE t.createdAt < :limite")
    int deleteAnterioresA(@Param("limite") Instant limite);
}