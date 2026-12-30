package com.example.orderservice.config;

import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.extern.slf4j.Slf4j;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.ExchangeBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@Slf4j
public class RabbitMQConfig {

    public static final String EXCHANGE = "orders.exchange";
    public static final String ORDER_CREATED_RK = "order.created";
    public static final String PAYMENT_COMPLETED_QUEUE = "order.payment-completed.queue";
    public static final String PAYMENT_COMPLETED_RK = "payment.completed";

    public static final String DLX = "orders.dlx";
    public static final String PAYMENT_COMPLETED_DLQ = "order.payment-completed.dlq";
    public static final String PAYMENT_COMPLETED_DLQ_RK = "payment.completed.dlq";
    public static final String ORDER_CANCELLED_RK = "order.cancelled";

    @Bean
    public Queue paymentCompletedQueue() {
        return QueueBuilder.durable(PAYMENT_COMPLETED_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", PAYMENT_COMPLETED_DLQ_RK)
                .build();
    }

    @Bean
    public Queue paymentCompletedDlq() {
        return QueueBuilder.durable(PAYMENT_COMPLETED_DLQ).build();
    }

    @Bean
    public TopicExchange ordersExchange() {
        return ExchangeBuilder.topicExchange(EXCHANGE).durable(true).build();
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder.directExchange(DLX).durable(true).build();
    }

    @Bean
    public Binding paymentCompletedBinding() {
        return BindingBuilder.bind(paymentCompletedQueue())
                .to(ordersExchange())
                .with(PAYMENT_COMPLETED_RK);
    }

    @Bean
    public Binding paymentCompletedDlqBinding() {
        return BindingBuilder.bind(paymentCompletedDlq())
                .to(deadLetterExchange())
                .with(PAYMENT_COMPLETED_DLQ_RK);
    }

    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory,
                                        MessageConverter jsonMessageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter);
        template.setMandatory(true);

        // 1. Confirma se a mensagem chegou na Exchange do RabbitMQ
        template.setConfirmCallback((correlationData, ack, cause) -> {
            String id = correlationData != null ? correlationData.getId() : "sem-id";
            if (ack) {
                log.info("Mensagem confirmada pelo broker. id={}", id);
            } else {
                log.error("Falha ao confirmar mensagem no broker. id={}, causa={}", id, cause);
            }
        });

        // 2. Dispara quando a Exchange NÃO encontra nenhuma fila para a routing key
        template.setReturnsCallback(returned -> {
            log.error("Mensagem não roteada! exchange={}, routingKey={}, replyCode={}, replyText={}",
                    returned.getExchange(),
                    returned.getRoutingKey(),
                    returned.getReplyCode(),
                    returned.getReplyText());
        });

        return template;
    }
}