package com.example.orderservice.messaging;

import com.example.orderservice.domain.OutboxEvent;
import com.example.orderservice.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisherWorker {

    private final OutboxEventRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;

    @Scheduled(fixedDelay = 3000) // roda a cada 3 segundos
    @Transactional
    public void publicarPendentes() {
        List<OutboxEvent> pendentes = outboxRepository.findPendingForUpdate(20);

        for (OutboxEvent event : pendentes) {
            try {
                // Envia o JSON bruto preservando content-type application/json
                Message message = MessageBuilder
                        .withBody(event.getPayload().getBytes(StandardCharsets.UTF_8))
                        .setContentType(MessageProperties.CONTENT_TYPE_JSON)
                        .setMessageId(event.getId().toString())
                        .build();

                CorrelationData correlationData = new CorrelationData(event.getId().toString());
                rabbitTemplate.send(event.getExchange(), event.getRoutingKey(), message, correlationData);

                // Aguarda o ACK real do RabbitMQ antes de marcar como PUBLISHED
                CorrelationData.Confirm confirm = correlationData.getFuture().get(5, TimeUnit.SECONDS);
                if (confirm != null && confirm.isAck()) {
                    event.setStatus("PUBLISHED");
                    event.setPublishedAt(Instant.now());
                    event.setLastError(null);
                    log.info("Outbox publicado com sucesso. id={}, rk={}", event.getId(), event.getRoutingKey());
                } else {
                    registrarFalha(event, confirm != null ? confirm.getReason() : "NACK sem motivo");
                }
            } catch (Exception e) {
                registrarFalha(event, e.getMessage());
            }
        }
    }

    private void registrarFalha(OutboxEvent event, String erro) {
        event.setRetryCount(event.getRetryCount() + 1);
        event.setLastError(erro);
        log.error("Falha ao publicar outbox id={}, tentativa={}, erro={}",
                event.getId(), event.getRetryCount(), erro);
    }
}