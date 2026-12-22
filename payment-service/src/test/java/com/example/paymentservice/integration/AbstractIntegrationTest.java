package com.example.paymentservice.integration;

import com.example.paymentservice.config.MessagingProperties;
import com.example.paymentservice.dto.OrderCreatedEvent;
import com.example.paymentservice.repository.PaymentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Não adicione @MockBean ou propriedades nas subclasses: um segundo contexto em cache
// teria outro listener consumindo da mesma fila.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
abstract class AbstractIntegrationTest {

    protected static final Duration LIMITE = Duration.ofSeconds(15);

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3-management-alpine");

    static {
        POSTGRES.start();
        RABBIT.start();
    }

    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected RabbitTemplate rabbitTemplate;
    @Autowired protected AmqpAdmin amqpAdmin;
    @Autowired protected MessagingProperties messaging;
    @Autowired protected PaymentRepository payments;

    @BeforeEach
    void limparDados() {
        amqpAdmin.purgeQueue(messaging.orderCreatedQueue(), false);
        amqpAdmin.purgeQueue(messaging.orderCreatedDlq(), false);
        jdbc.execute("TRUNCATE TABLE payments");
    }

    /** Publica como o order-service, inclusive com o __TypeId__ da classe dele. */
    protected void publicarPedido(OrderCreatedEvent evento) {
        rabbitTemplate.convertAndSend(messaging.exchange(), messaging.orderCreatedRoutingKey(), evento,
                mensagem -> {
                    mensagem.getMessageProperties()
                            .setHeader("__TypeId__", "com.example.orderservice.dto.OrderCreatedEvent");
                    return mensagem;
                });
    }

    protected static OrderCreatedEvent evento(UUID pedidoId, String metodo) {
        return new OrderCreatedEvent(pedidoId, UUID.randomUUID(), new BigDecimal("150.00"), metodo);
    }

    /** Cria o pagamento pelo fluxo real (mensagem) e devolve o id. */
    protected UUID criarPagamento(UUID pedidoId, String metodo) {
        publicarPedido(evento(pedidoId, metodo));
        await().atMost(LIMITE).untilAsserted(() -> assertThat(payments.existsByPedidoId(pedidoId)).isTrue());
        return payments.findByPedidoId(pedidoId).orElseThrow().getId();
    }

    protected String coluna(String nome, UUID pagamentoId) {
        // 'nome' vem apenas de constantes dos testes
        return jdbc.queryForObject("select " + nome + " from payments where id = ?", String.class, pagamentoId);
    }
}
