package com.example.orderservice.integration;

import com.example.orderservice.dto.LoginRequest;
import com.example.orderservice.dto.RegisterRequest;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthIntegrationTest extends AbstractIntegrationTest {

    private static final String EMAIL = "auth@teste.com";
    private static final String SENHA = "senha-de-teste-123";

    @Test
    @DisplayName("refresh token reutilizado após rotação retorna 401")
    void deveRejeitarRefreshTokenReutilizado() throws Exception {
        JsonNode login = registrarEFazerLogin(EMAIL);
        String refreshOriginal = login.get("refreshToken").asText();

        // Primeira troca: funciona
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshOriginal + "\"}"))
                .andExpect(status().isOk());

        // Segunda troca com o mesmo token antigo: deve falhar
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshOriginal + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("refresh token expirado retorna 401")
    void deveRejeitarRefreshTokenExpirado() throws Exception {
        JsonNode login = registrarEFazerLogin(EMAIL);
        String refreshToken = login.get("refreshToken").asText();

        // Força expiração no banco
        jdbc.update("UPDATE refresh_tokens SET expira_em = NOW() - INTERVAL '1 hour'");

        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("refresh token revogado por logout retorna 401")
    void deveRejeitarRefreshTokenAposLogout() throws Exception {
        JsonNode login = registrarEFazerLogin(EMAIL);
        String accessToken = "Bearer " + login.get("accessToken").asText();
        String refreshToken = login.get("refreshToken").asText();

        mockMvc.perform(post("/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("JWT com assinatura falsa/adulterada retorna 401")
    void deveRejeitarJwtComAssinaturaFalsa() throws Exception {
        JsonNode login = registrarEFazerLogin(EMAIL);
        String accessToken = login.get("accessToken").asText();

        // Altera o último caractere da assinatura
        char ultimo = accessToken.charAt(accessToken.length() - 1);
        String tokenAdulterado = accessToken.substring(0, accessToken.length() - 1)
                + (ultimo == 'a' ? 'b' : 'a');

        mockMvc.perform(get("/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenAdulterado))
                .andExpect(status().isUnauthorized());
    }

    private JsonNode registrarEFazerLogin(String email) throws Exception {
        mockMvc.perform(post("/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new RegisterRequest("Cliente Auth", email, SENHA))))
                .andExpect(status().isCreated());

        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new LoginRequest(email, SENHA))))
                .andExpect(status().isOk())
                .andReturn();

        return corpo(result);
    }
}