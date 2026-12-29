package com.example.paymentservice.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.DefaultJackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class RabbitMQConfig {

    private final MessagingProperties props;
    public static final String ORDER_CANCELLED_QUEUE = "payment.order-cancelled.queue";
    public static final String ORDER_CANCELLED_RK = "order.cancelled";
    public static final String ORDER_CANCELLED_DLQ = "payment.order-cancelled.dlq";

    @Bean
    public Queue orderCancelledQueue() {
        return QueueBuilder.durable(ORDER_CANCELLED_QUEUE)
                .deadLetterExchange(props.deadLetterExchange())
                .deadLetterRoutingKey(ORDER_CANCELLED_DLQ)
                .build();
    }

    @Bean
    public Queue orderCancelledDlq() {
        return QueueBuilder.durable(ORDER_CANCELLED_DLQ).build();
    }

    @Bean
    public Binding orderCancelledBinding(TopicExchange ordersExchange) {
        return BindingBuilder.bind(orderCancelledQueue())
                .to(ordersExchange)
                .with(ORDER_CANCELLED_RK);
    }

    @Bean
    public Binding orderCancelledDlqBinding() {
        return BindingBuilder.bind(orderCancelledDlq())
                .to(deadLetterExchange())
                .with(ORDER_CANCELLED_DLQ);
    }

    /** Exchange compartilhada com o order-service (a declaração é idempotente se os atributos forem iguais). */
    @Bean
    public TopicExchange ordersExchange() {
        return ExchangeBuilder.topicExchange(props.exchange()).durable(true).build();
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder.directExchange(props.deadLetterExchange()).durable(true).build();
    }

    /** Fila de consumo; mensagens rejeitadas/esgotadas vão para a DLQ. */
    @Bean
    public Queue orderCreatedQueue() {
        return QueueBuilder.durable(props.orderCreatedQueue())
                .deadLetterExchange(props.deadLetterExchange())
                .deadLetterRoutingKey(props.orderCreatedDlq())
                .build();
    }

    @Bean
    public Queue orderCreatedDlq() {
        return QueueBuilder.durable(props.orderCreatedDlq()).build();
    }

    @Bean
    public Binding orderCreatedBinding() {
        return BindingBuilder.bind(orderCreatedQueue())
                .to(ordersExchange())
                .with(props.orderCreatedRoutingKey());
    }

    @Bean
    public Binding orderCreatedDlqBinding() {
        return BindingBuilder.bind(orderCreatedDlq())
                .to(deadLetterExchange())
                .with(props.orderCreatedDlq());
    }

    /**
     * Conversor JSON. O Spring Boot aplica automaticamente este bean ao RabbitTemplate
     * e ao container dos @RabbitListener.
     * <p>
     * INFERRED: o tipo é inferido pelo parâmetro do método do listener, ignorando o header
     * __TypeId__ enviado pelo order-service (cuja classe/pacote é diferente). Assim não há
     * deserialização de classes arbitrárias vindas da mensagem.
     */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter(objectMapper);
        DefaultJackson2JavaTypeMapper typeMapper = new DefaultJackson2JavaTypeMapper();
        typeMapper.setTypePrecedence(Jackson2JavaTypeMapper.TypePrecedence.INFERRED);
        typeMapper.setTrustedPackages("com.example.paymentservice.dto");
        converter.setJavaTypeMapper(typeMapper);
        return converter;
    }
}