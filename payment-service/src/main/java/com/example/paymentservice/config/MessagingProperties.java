package com.example.paymentservice.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.messaging")
public record MessagingProperties(
        @NotBlank String exchange,
        @NotBlank String orderCreatedQueue,
        @NotBlank String orderCreatedRoutingKey,
        @NotBlank String paymentCompletedRoutingKey,
        @NotBlank String deadLetterExchange,
        @NotBlank String orderCreatedDlq
) {
}
