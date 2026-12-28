package com.example.orderservice.service;

import com.example.orderservice.config.JwtProperties;
import com.example.orderservice.domain.RefreshToken;
import com.example.orderservice.domain.Usuario;
import com.example.orderservice.dto.RefreshTokenResult;
import com.example.orderservice.exception.InvalidRefreshTokenException;
import com.example.orderservice.repository.RefreshTokenRepository;
import com.example.orderservice.util.TokenHashUtil;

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
    public RefreshTokenResult criar(Usuario usuario) {
        String rawToken = UUID.randomUUID().toString();
        String hashedToken = TokenHashUtil.sha256(rawToken);

        RefreshToken refreshToken = RefreshToken.builder()
                .token(hashedToken) // No banco vai APENAS o hash
                .usuario(usuario)
                .expiraEm(Instant.now().plus(props.refreshTokenTtl()))
                .build();

        RefreshToken salvo = refreshTokenRepository.save(refreshToken);

        // Retorna o rawToken para o Controller enviar ao cliente (cookie/JSON)
        return new RefreshTokenResult(rawToken, salvo);
    }

    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public RefreshTokenResult rotacionar(String tokenApresentado) {
        String hashedToken = TokenHashUtil.sha256(tokenApresentado);

        RefreshToken atual = refreshTokenRepository.findByToken(hashedToken)
                .orElseThrow(InvalidRefreshTokenException::new);

        if (atual.estaExpirado()) {
            refreshTokenRepository.deleteByTokenValue(hashedToken);
            throw new InvalidRefreshTokenException();
        }

        int removidos = refreshTokenRepository.deleteByTokenValue(hashedToken);
        if (removidos == 0) {
            throw new InvalidRefreshTokenException();
        }
        return criar(atual.getUsuario());
    }

    @Transactional
    public void revogar(String token) {
        String hashedToken = TokenHashUtil.sha256(token);
        refreshTokenRepository.deleteByTokenValue(hashedToken);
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
