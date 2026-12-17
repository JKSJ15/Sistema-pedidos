package com.example.paymentservice.messaging;

import com.example.paymentservice.config.MessagingProperties;
import com.example.paymentservice.dto.PaymentResultEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventPublisher {

    private final RabbitTemplate rabbitTemplate;
    private final MessagingProperties props;

    /**
     * Se houver transação ativa, publica somente APÓS o commit: o order-service nunca recebe
     * "APROVADO" de um pagamento cujo UPDATE sofreu rollback.
     * <p>
     * Limitação conhecida: se o broker estiver fora do ar após o commit, o evento se perde
     * (apenas log de erro). A solução definitiva é o padrão Transactional Outbox.
     */
    public void publishResult(PaymentResultEvent event) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send(event);
                }
            });
        } else {
            send(event);
        }
    }

    private void send(PaymentResultEvent event) {
        try {
            rabbitTemplate.convertAndSend(props.exchange(), props.paymentCompletedRoutingKey(), event);
            log.info("Evento payment.completed publicado: pedidoId={} status={}", event.pedidoId(), event.status());
        } catch (Exception e) {
            log.error("FALHA ao publicar payment.completed: pedidoId={} status={}",
                    event.pedidoId(), event.status(), e);
        }
    }
}
