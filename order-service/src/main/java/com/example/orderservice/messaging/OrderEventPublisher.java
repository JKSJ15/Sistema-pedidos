package com.example.orderservice.messaging;

import com.example.orderservice.config.RabbitMQConfig;
import com.example.orderservice.domain.OutboxEvent;
import com.example.orderservice.dto.OrderCancelledEvent;
import com.example.orderservice.dto.OrderCreatedEvent;
import com.example.orderservice.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventPublisher {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onOrderCreated(OrderCreatedEvent event) {
        salvarNoOutbox(RabbitMQConfig.ORDER_CREATED_RK, event);
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onOrderCancelled(OrderCancelledEvent event) {
        salvarNoOutbox(RabbitMQConfig.ORDER_CANCELLED_RK, event);
    }

    private void salvarNoOutbox(String routingKey, Object event) {
        try {
            String json = objectMapper.writeValueAsString(event);
            OutboxEvent outbox = OutboxEvent.builder()
                    .id(UUID.randomUUID())
                    .exchange(RabbitMQConfig.EXCHANGE)
                    .routingKey(routingKey)
                    .payload(json)
                    .status("PENDING")
                    .retryCount(0)
                    .createdAt(Instant.now())
                    .build();

            outboxRepository.save(outbox);
            log.info("Evento {} salvo no outbox. id={}", routingKey, outbox.getId());
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Erro ao serializar evento para o outbox: " + routingKey, e);
        }
    }
}