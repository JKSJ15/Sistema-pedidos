package com.example.orderservice.mensaging;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import com.example.orderservice.config.RabbitMQConfig;
import com.example.orderservice.dto.PaymentResultEvent;
import com.example.orderservice.service.PedidoService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentCompletedListener {

    private final PedidoService pedidoService;

    @RabbitListener(queues = RabbitMQConfig.PAYMENT_COMPLETED_QUEUE)
    public void handle(PaymentResultEvent event) {
        pedidoService.atualizarStatusPorPagamento(event.pedidoId(), event.status());
    }
}
