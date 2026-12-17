package com.example.paymentservice.messaging;

import com.example.paymentservice.dto.OrderCreatedEvent;
import com.example.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedListener {

    private final PaymentService paymentService;

    @RabbitListener(queues = "${app.messaging.order-created-queue}")
    public void handle(OrderCreatedEvent event) {
        validar(event);
        log.info("order.created recebido: pedidoId={}", event.pedidoId());

        try {
            paymentService.processarPedidoCriado(event);
        } catch (IllegalArgumentException e) {
            // método de pagamento desconhecido: reentregar não resolve -> DLQ
            throw new AmqpRejectAndDontRequeueException("metodoPagamento inválido no evento", e);
        } catch (DataIntegrityViolationException e) {
            // Corrida: outro consumidor criou o pagamento do mesmo pedido. Idempotência => ignora.
            if (paymentService.existePagamentoParaPedido(event.pedidoId())) {
                log.info("Pagamento duplicado ignorado: pedidoId={}", event.pedidoId());
                return;
            }
            throw e;
        }
    }

    private void validar(OrderCreatedEvent e) {
        boolean invalido = e == null
                || e.pedidoId() == null
                || e.usuarioId() == null
                || e.valorTotal() == null || e.valorTotal().signum() <= 0
                || e.metodoPagamento() == null || e.metodoPagamento().isBlank();
        if (invalido) {
            throw new AmqpRejectAndDontRequeueException("Evento order.created inválido");
        }
    }
}
