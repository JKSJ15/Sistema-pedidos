package com.example.paymentservice.messaging;

import com.example.paymentservice.dto.OrderCancelledEvent;
import com.example.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCancelledListener {

    private final PaymentService paymentService;

    @RabbitListener(queues = "${app.messaging.order-cancelled-queue:payment.order-cancelled.queue}")
    public void handle(OrderCancelledEvent event) {
        if (event == null || event.pedidoId() == null) {
            throw new AmqpRejectAndDontRequeueException("Evento order.cancelled inválido");
        }
        log.info("order.cancelled recebido: pedidoId={}", event.pedidoId());
        paymentService.cancelarPorPedido(event.pedidoId());
    }
}
