package com.example.orderservice.controller;

import com.example.orderservice.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import com.example.orderservice.config.AuthenticatedUser;
import com.example.orderservice.dto.PageResponse;
import com.example.orderservice.dto.PedidoRequest;
import com.example.orderservice.dto.PedidoResponse;
import com.example.orderservice.service.PedidoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@Tag(name = "Pedidos", description = "Pedidos do usuário autenticado")
@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class PedidoController {

    private final PedidoService pedidoService;

    @Operation(summary = "Criar pedido",
            description = "Reserva o estoque e publica order.created; o pagamento é criado no payment-service.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "404", description = "Produto não encontrado ou inativo")
    @ApiResponse(responseCode = "409", description = "Estoque insuficiente")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<PedidoResponse> criar(@AuthenticationPrincipal AuthenticatedUser user,
                                                @Valid @RequestBody PedidoRequest request) {
        PedidoResponse criado = pedidoService.criar(user.id(), request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(criado.id()).toUri();
        return ResponseEntity.created(location).body(criado);
    }

    @Operation(summary = "Listar meus pedidos",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @GetMapping
    public PageResponse<PedidoResponse> listar(
            @AuthenticationPrincipal AuthenticatedUser user,
            @ParameterObject @PageableDefault(size = 20, sort = "criadoEm", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.from(pedidoService.listarDoUsuario(user.id(), pageable));
    }

    @Operation(summary = "Buscar pedido",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "404", description = "Pedido não encontrado")
    @GetMapping("/{id}")
    public PedidoResponse buscar(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return pedidoService.buscarDoUsuario(id, user.id());
    }

    @Operation(summary = "Cancelar pedido",
            description = "Devolve o estoque. Permitido em até 24 horas.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "404", description = "Pedido não encontrado")
    @ApiResponse(responseCode = "409", description = "Pedido não está PENDENTE ou passou de 24 horas")
    @PatchMapping("/{id}/cancel")
    public PedidoResponse cancelar(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return pedidoService.cancelar(id, user.id());
    }
}
