package com.example.orderservice.repository;

import com.example.orderservice.domain.RefreshToken;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    @EntityGraph(attributePaths = "usuario")
    Optional<RefreshToken> findByToken(String token);

    /**
     * Delete atômico: retorna 1 apenas para quem "consumiu" o token.
     * Se duas requisições tentarem rotacionar o mesmo token, só uma vence.
     */
    @Modifying
    @Query("delete from RefreshToken r where r.token = :token")
    int deleteByTokenValue(@Param("token") String token);

    @Modifying
    @Query("delete from RefreshToken r where r.usuario.id = :usuarioId")
    void deleteAllByUsuarioId(@Param("usuarioId") UUID usuarioId);

    @Modifying
    @Query("delete from RefreshToken r where r.expiraEm < :agora")
    int deleteAllExpiredBefore(@Param("agora") Instant agora);
}
