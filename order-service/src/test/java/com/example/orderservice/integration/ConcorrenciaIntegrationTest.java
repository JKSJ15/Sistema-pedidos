package com.example.orderservice.integration;

import com.example.orderservice.service.PedidoService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class ConcorrenciaIntegrationTest extends AbstractIntegrationTest {

    @Autowired private PedidoService pedidoService;

    @Test
    @DisplayName("dois clientes disputando a última unidade: exatamente 1 recebe 201 e 1 recebe 409")
    void deveEvitarVendaDuplicadaDaUltimaUnidade() throws Exception {
        UUID produtoId = criarProduto(1);
        String token1 = registrarELogar("cliente1@teste.com");
        String token2 = registrarELogar("cliente2@teste.com");
        String body = json(pedido(produtoId, 1));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch pronto = new CountDownLatch(2);
        CountDownLatch largada = new CountDownLatch(1);

        Callable<Integer> comprar1 = () -> {
            pronto.countDown();
            largada.await();
            return mockMvc.perform(post("/orders")
                            .header(HttpHeaders.AUTHORIZATION, token1)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andReturn().getResponse().getStatus();
        };

        Callable<Integer> comprar2 = () -> {
            pronto.countDown();
            largada.await();
            return mockMvc.perform(post("/orders")
                            .header(HttpHeaders.AUTHORIZATION, token2)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andReturn().getResponse().getStatus();
        };

        Future<Integer> r1 = pool.submit(comprar1);
        Future<Integer> r2 = pool.submit(comprar2);

        pronto.await();
        largada.countDown();

        List<Integer> status = List.of(r1.get(), r2.get());
        pool.shutdown();

        assertThat(status).containsExactlyInAnyOrder(201, 409);
        assertThat(estoque(produtoId)).isZero();
    }

    @Test
    @DisplayName("cancelamento simultâneo com aprovação mantém estado final consistente")
    void deveManterConsistenciaEntreCancelamentoEAprovacao() throws Exception {
        String email = "concorrencia@teste.com";
        String token = registrarELogar(email);
        UUID produtoId = criarProduto(5);
        UUID pedidoId = criarPedido(token, produtoId, 2);
        UUID usuarioId = jdbc.queryForObject("select id from users where email = ?", UUID.class, email);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch pronto = new CountDownLatch(2);
        CountDownLatch largada = new CountDownLatch(1);

        Future<?> fCancelar = pool.submit(() -> {
            pronto.countDown();
            try {
                largada.await();
                pedidoService.cancelar(pedidoId, usuarioId);
            } catch (Exception ignored) {
                // Se a aprovação venceu a corrida, cancelar falha com InvalidOrderStatusException ou lock
            }
        });

        Future<?> fAprovar = pool.submit(() -> {
            pronto.countDown();
            try {
                largada.await();
                pedidoService.atualizarStatusPorPagamento(pedidoId, "APROVADO");
            } catch (Exception ignored) {
                // Se o cancelamento venceu a corrida, a atualização é ignorada ou sofre conflito de versão
            }
        });

        pronto.await();
        largada.countDown();

        fCancelar.get();
        fAprovar.get();
        pool.shutdown();

        String statusFinal = statusPedido(pedidoId);
        assertThat(statusFinal).isIn("PAGO", "CANCELADO");
        if ("PAGO".equals(statusFinal)) {
            assertThat(estoque(produtoId)).isEqualTo(3);
        } else {
            assertThat(estoque(produtoId)).isEqualTo(5);
        }
    }
}