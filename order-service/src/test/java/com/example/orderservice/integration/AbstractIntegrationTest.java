package com.example.orderservice.integration;

import com.example.orderservice.config.AdminBootstrap;
import com.example.orderservice.config.RabbitMQConfig;
import com.example.orderservice.domain.PaymentMethod;
import com.example.orderservice.dto.ItemPedidoRequest;
import com.example.orderservice.dto.LoginRequest;
import com.example.orderservice.dto.PedidoRequest;
import com.example.orderservice.dto.ProdutoRequest;
import com.example.orderservice.dto.RegisterRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Não adicione @MockBean ou propriedades nas subclasses: um segundo contexto em cache
// teria outro listener consumindo da mesma fila.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
abstract class AbstractIntegrationTest {

    protected static final Duration LIMITE = Duration.ofSeconds(15);

    private static final String ADMIN_EMAIL = "admin@teste.com";
    private static final String SENHA = "senha-de-teste-123";

    // Singleton Container: sobe uma vez por JVM; o Ryuk remove ao final
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @ServiceConnection
    static final RabbitMQContainer RABBIT = new RabbitMQContainer("rabbitmq:3-management-alpine");

    @ServiceConnection(name = "redis")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static {
        POSTGRES.start();
        RABBIT.start();
        REDIS.start();
    }

    // Tem precedência sobre o .env importado pelo application.yml
    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registry) {
        registry.add("security.jwt.secret", () -> "segredo-exclusivo-de-testes-com-mais-de-32-caracteres");
        registry.add("app.bootstrap-admin.email", () -> ADMIN_EMAIL);
        registry.add("app.bootstrap-admin.password", () -> SENHA);
    }

    @Autowired protected MockMvc mockMvc;
    @Autowired protected ObjectMapper objectMapper;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected RabbitTemplate rabbitTemplate;
    @Autowired protected AmqpAdmin amqpAdmin;
    @Autowired protected StringRedisTemplate redis;
    @Autowired private AdminBootstrap adminBootstrap;

    @BeforeEach
    void limparDados() {
        jdbc.execute("TRUNCATE TABLE order_items, orders, products, refresh_tokens, users CASCADE");
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> {
            c.serverCommands().flushDb(); // o TRUNCATE não passa pelo cache
            return null;
        });
        amqpAdmin.purgeQueue(RabbitMQConfig.PAYMENT_COMPLETED_QUEUE, false);
        adminBootstrap.run(new DefaultApplicationArguments()); // o TRUNCATE apagou o admin
    }

    // ---------- helpers ----------

    protected String tokenAdmin() throws Exception {
        return login(ADMIN_EMAIL);
    }

    protected String registrarELogar(String email) throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RegisterRequest("Cliente", email, SENHA))))
                .andExpect(status().isCreated());
        return login(email);
    }

    private String login(String email) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new LoginRequest(email, SENHA))))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + corpo(result).get("accessToken").asText();
    }

    protected UUID criarProduto(int estoque) throws Exception {
        MvcResult result = mockMvc.perform(post("/products")
                        .header(HttpHeaders.AUTHORIZATION, tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ProdutoRequest("Teclado", "Mecânico", new BigDecimal("100.00"), estoque, true))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(corpo(result).get("id").asText());
    }

    protected UUID criarPedido(String token, UUID produtoId, int quantidade) throws Exception {
        MvcResult result = mockMvc.perform(post("/orders")
                        .header(HttpHeaders.AUTHORIZATION, token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(pedido(produtoId, quantidade))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(corpo(result).get("id").asText());
    }

    protected static PedidoRequest pedido(UUID produtoId, int quantidade) {
        return new PedidoRequest(List.of(new ItemPedidoRequest(produtoId, quantidade)), PaymentMethod.PIX);
    }

    protected String json(Object valor) throws IOException {
        return objectMapper.writeValueAsString(valor);
    }

    protected JsonNode corpo(MvcResult result) throws IOException {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    protected int estoque(UUID produtoId) {
        return jdbc.queryForObject("select quantidade_estoque from products where id = ?", Integer.class, produtoId);
    }

    protected String statusPedido(UUID pedidoId) {
        return jdbc.queryForObject("select status from orders where id = ?", String.class, pedidoId);
    }

    protected int contador(String coluna, String email) {
        // 'coluna' vem apenas de constantes dos testes
        return jdbc.queryForObject("select " + coluna + " from users where email = ?", Integer.class, email);
    }
}
