package com.example.orderservice.controller;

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

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class PedidoController {

    private final PedidoService pedidoService;

    @PostMapping
    public ResponseEntity<PedidoResponse> criar(@AuthenticationPrincipal AuthenticatedUser user,
                                                @Valid @RequestBody PedidoRequest request) {
        PedidoResponse criado = pedidoService.criar(user.id(), request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(criado.id()).toUri();
        return ResponseEntity.created(location).body(criado);
    }

    @GetMapping
    public PageResponse<PedidoResponse> listar(
            @AuthenticationPrincipal AuthenticatedUser user,
            @PageableDefault(size = 20, sort = "criadoEm", direction = Sort.Direction.DESC) Pageable pageable) {
        return PageResponse.from(pedidoService.listarDoUsuario(user.id(), pageable));
    }

    @GetMapping("/{id}")
    public PedidoResponse buscar(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return pedidoService.buscarDoUsuario(id, user.id());
    }

    @PatchMapping("/{id}/cancel")
    public PedidoResponse cancelar(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return pedidoService.cancelar(id, user.id());
    }
}
