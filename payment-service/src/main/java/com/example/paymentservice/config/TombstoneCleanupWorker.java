package com.example.paymentservice.config;

import java.time.Duration;
import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.paymentservice.repository.PedidoCanceladoTombstoneRepository;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class TombstoneCleanupWorker {

    private final PedidoCanceladoTombstoneRepository tombstoneRepository;

    // Roda todo dia às 03:00 da manhã
    @Scheduled(cron = "0 0 3 * * *")
    @Transactional
    public void limparTombstonesAntigos() {
        Instant limite = Instant.now().minus(Duration.ofDays(30));
        int removidos = tombstoneRepository.deleteAnterioresA(limite);
        if (removidos > 0) {
            log.info("Limpeza de tombstones concluída: {} registro(s) removido(s) anterior(es) a {}", removidos, limite);
        }
    }
}
