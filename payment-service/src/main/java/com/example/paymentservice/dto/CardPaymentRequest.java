package com.example.paymentservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CardPaymentRequest(
        @NotBlank(message = "O número do cartão é obrigatório")
        @Pattern(regexp = "\\d{13,19}", message = "O número do cartão deve conter de 13 a 19 dígitos")
        @Schema(example = "4111111111111111")
        String numeroCartao,

        @NotBlank(message = "O nome do titular é obrigatório")
        @Size(max = 100, message = "O nome do titular deve ter no máximo 100 caracteres")
        @Schema(example = "MARIA SILVA")
        String nomeTitular,

        @NotBlank(message = "A validade é obrigatória")
        @Pattern(regexp = "(0[1-9]|1[0-2])/\\d{2}", message = "A validade deve estar no formato MM/YY")
        @Schema(example = "12/30")
        String validade,

        @NotBlank(message = "O CVV é obrigatório")
        @Pattern(regexp = "\\d{3,4}", message = "O CVV deve conter 3 ou 4 dígitos")
        @Schema(example = "123")
        String cvv
) {
    /** Evita vazar PAN/CVV em logs caso o objeto seja impresso. */
    @Override
    public String toString() {
        return "CardPaymentRequest[***]";
    }
}
