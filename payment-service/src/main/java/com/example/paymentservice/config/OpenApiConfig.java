package com.example.paymentservice.config;

import com.example.paymentservice.dto.ApiError;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    public static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Sistema de Pedidos - Payment Service")
                        .version("0.1.0")
                        .description("Pagamentos via Pix e cartão (simulados).\n\nUse o accessToken obtido no order-service (POST /auth/login) no botão Authorize. O pagamento é criado de forma assíncrona após o pedido."))
                .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")));
    }

    /** Toda resposta 4xx documentada usa o formato padrão de erro (ApiError). */
    @Bean
    public OpenApiCustomizer respostasDeErro() {
        return api -> {
            ModelConverters.getInstance().readAll(ApiError.class)
                    .forEach(api.getComponents()::addSchemas);
            Content erro = new Content().addMediaType("application/json",
                    new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError")));
            api.getPaths().values().forEach(path -> path.readOperations().forEach(operacao ->
                    operacao.getResponses().forEach((codigo, resposta) -> {
                        if (codigo.startsWith("4")) {
                            resposta.setContent(erro);
                        }
                    })));
        };
    }
}
