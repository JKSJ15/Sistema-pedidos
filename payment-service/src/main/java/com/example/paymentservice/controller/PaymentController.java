package com.example.paymentservice.controller;

import com.example.paymentservice.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.example.paymentservice.dto.CardPaymentRequest;
import com.example.paymentservice.dto.PaymentResponse;
import com.example.paymentservice.service.PaymentService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@Tag(name = "Pagamentos", description = "Pix e cartão; acesso do dono ou ADMIN")
@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @Operation(summary = "Consultar o pagamento de um pedido",
            description = "Logo após criar o pedido pode retornar 404 por alguns instantes.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado")
    @ApiResponse(responseCode = "404", description = "Pagamento não encontrado ou de outro usuário")
    @GetMapping("/order/{pedidoId}")
    public PaymentResponse buscarPorPedido(
            @PathVariable UUID pedidoId,
            @AuthenticationPrincipal Jwt jwt) {
        return paymentService.buscarPorPedido(pedidoId, usuarioId(jwt), isAdmin(jwt));
    }

    @Operation(summary = "Confirmar Pix (simulação do banco)",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado")
    @ApiResponse(responseCode = "404", description = "Pagamento não encontrado ou de outro usuário")
    @ApiResponse(responseCode = "409", description = "Método incompatível ou pagamento não está aguardando")
    /** Simula o webhook do banco confirmando o Pix. */
    @PostMapping("/{id}/pix/confirm")
    public PaymentResponse confirmarPix(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return paymentService.confirmarPix(id, usuarioId(jwt), isAdmin(jwt));
    }

    @Operation(summary = "Pagar com cartão de crédito ou débito",
            description = "Recusa retorna 200 com status RECUSADO. Cartões terminados em 0000 são recusados.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "401", description = "Token ausente, inválido ou expirado")
    @ApiResponse(responseCode = "404", description = "Pagamento não encontrado ou de outro usuário")
    @ApiResponse(responseCode = "409", description = "Método incompatível ou pagamento não está aguardando")
    @PostMapping("/{id}/card")
    public PaymentResponse pagarComCartao(
            @PathVariable UUID id,
            @Valid @RequestBody CardPaymentRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return paymentService.pagarComCartao(id, request, usuarioId(jwt), isAdmin(jwt));
    }

    private UUID usuarioId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    private boolean isAdmin(Jwt jwt) {
        String role = jwt.getClaimAsString("role");
        return "ROLE_ADMIN".equals(role) || "ADMIN".equals(role);
    }
}