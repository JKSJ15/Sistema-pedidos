package com.example.orderservice.service;

import com.example.orderservice.exception.TooManyRequestsException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class RateLimitService {

    private final StringRedisTemplate redisTemplate;

    /**
     * Incrementa o contador para a chave e lança TooManyRequestsException se ultrapassar o limite.
     */
    public void verificarLimite(String chave, long maxTentativas, Duration janela, String mensagemErro) {
        String redisKey = "rate_limit:" + chave;

        Long tentativas = redisTemplate.opsForValue().increment(redisKey);
        if (tentativas == null) {
            return;
        }

        // Define o TTL apenas na primeira tentativa da janela
        if (tentativas == 1) {
            redisTemplate.expire(redisKey, janela);
        }

        if (tentativas > maxTentativas) {
            Long ttlSegundos = redisTemplate.getExpire(redisKey, TimeUnit.SECONDS);
            long espera = (ttlSegundos != null && ttlSegundos > 0) ? ttlSegundos : janela.toSeconds();
            throw new TooManyRequestsException(mensagemErro, espera);
        }
    }

    /**
     * Remove o contador (útil após login bem-sucedido).
     */
    public void limpar(String chave) {
        redisTemplate.delete("rate_limit:" + chave);
    }
}