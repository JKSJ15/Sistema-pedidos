package com.example.orderservice.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CacheProdutoIntegrationTest extends AbstractIntegrationTest {

    @Test
    void segundaLeituraVemDoCacheEPedidoInvalida() throws Exception {
        UUID id = criarProduto(10);
        esperarEstoque(id, 10);

        // Alteração direta no banco não invalida: prova que a resposta veio do Redis
        jdbc.update("update products set quantidade_estoque = 7 where id = ?", id);
        esperarEstoque(id, 10);

        // Um pedido muda o estoque e invalida o produto e a listagem
        criarPedido(registrarELogar("cache@teste.com"), id, 2);
        assertThat(redis.hasKey("order-service:v1:produto::" + id)).isFalse();
        esperarEstoque(id, 5);
    }

    private void esperarEstoque(UUID id, int esperado) throws Exception {
        mockMvc.perform(get("/products/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.quantidadeEstoque").value(esperado));
        mockMvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].quantidadeEstoque").value(esperado));
    }
}
