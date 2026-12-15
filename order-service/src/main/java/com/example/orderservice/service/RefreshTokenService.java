package com.example.orderservice.service;

import com.example.orderservice.config.JwtProperties;
import com.example.orderservice.domain.RefreshToken;
import com.example.orderservice.domain.Usuario;
import com.example.orderservice.exception.InvalidRefreshTokenException;
import com.example.orderservice.repository.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtProperties props;

    @Transactional
    public RefreshToken criar(Usuario usuario) {
        RefreshToken refreshToken = RefreshToken.builder()
                .token(UUID.randomUUID().toString())
                .usuario(usuario)
                .expiraEm(Instant.now().plus(props.refreshTokenTtl()))
                .build();
        return refreshTokenRepository.save(refreshToken);
    }

    /**
     * Valida o token e aplica rotação: o token apresentado é consumido (uso único)
     * e um novo é emitido. O delete atômico impede que dois requests reutilizem o mesmo token.
     */
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public RefreshToken rotacionar(String tokenApresentado) {
        RefreshToken atual = refreshTokenRepository.findByToken(tokenApresentado)
                .orElseThrow(InvalidRefreshTokenException::new);

        if (atual.estaExpirado()) {
            refreshTokenRepository.deleteByTokenValue(tokenApresentado);
            throw new InvalidRefreshTokenException();
        }

        int removidos = refreshTokenRepository.deleteByTokenValue(tokenApresentado);
        if (removidos == 0) {
            throw new InvalidRefreshTokenException();
        }
        return criar(atual.getUsuario());
    }

    @Transactional
    public void revogar(String token) {
        refreshTokenRepository.deleteByTokenValue(token);
    }

    @Transactional
    public void revogarTodosDoUsuario(UUID usuarioId) {
        refreshTokenRepository.deleteAllByUsuarioId(usuarioId);
    }

    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void limparTokensExpirados() {
        int removidos = refreshTokenRepository.deleteAllExpiredBefore(Instant.now());
        if (removidos > 0) {
            log.info("Limpeza agendada: {} refresh tokens expirados removidos", removidos);
        }
    }
}
