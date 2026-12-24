package com.example.orderservice.controller;

import com.example.orderservice.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springdoc.core.annotations.ParameterObject;
import com.example.orderservice.config.CacheConfig;
import com.example.orderservice.dto.PageResponse;
import com.example.orderservice.dto.ProdutoRequest;
import com.example.orderservice.dto.ProdutoResponse;
import com.example.orderservice.service.ProdutoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@Tag(name = "Produtos", description = "Catálogo (leituras cacheadas no Redis)")
@RestController
@RequestMapping("/products")
@RequiredArgsConstructor
public class ProdutoController {

    private final ProdutoService produtoService;

    @Operation(summary = "Listar produtos ativos",
            description = "Cache Redis com validade de CACHE_TTL (padrão 5 minutos).")
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @GetMapping
    // Cacheado aqui porque PageResponse (diferente de Page) pode ser reconstruído a partir do JSON
    @Cacheable(cacheNames = CacheConfig.PRODUTOS,
            key = "#pageable.pageNumber + ':' + #pageable.pageSize + ':' + #pageable.sort")
    public PageResponse<ProdutoResponse> listar(
            @ParameterObject @PageableDefault(size = 20, sort = "nome", direction = Sort.Direction.ASC) Pageable pageable) {
        return PageResponse.from(produtoService.listarAtivos(pageable));
    }

    @Operation(summary = "Buscar produto ativo",
            description = "Cache Redis com validade de CACHE_TTL (padrão 5 minutos).")
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Produto não encontrado")
    @GetMapping("/{id}")
    public ProdutoResponse buscar(@PathVariable UUID id) {
        return produtoService.buscarAtivo(id);
    }

    @Operation(summary = "Criar produto",
            description = "Se ativo for omitido, o produto é criado ativo.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "403", description = "Restrito a ADMIN")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<ProdutoResponse> criar(@Valid @RequestBody ProdutoRequest request) {
        ProdutoResponse criado = produtoService.criar(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(criado.id()).toUri();
        return ResponseEntity.created(location).body(criado);
    }

    @Operation(summary = "Atualizar produto",
            description = "Substitui os dados: omitir descricao apaga a descrição; omitir ativo mantém o valor atual.",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "200", description = "Sucesso", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "403", description = "Restrito a ADMIN")
    @ApiResponse(responseCode = "404", description = "Produto não encontrado")
    @PutMapping("/{id}")
    public ProdutoResponse atualizar(@PathVariable UUID id, @Valid @RequestBody ProdutoRequest request) {
        return produtoService.atualizar(id, request);
    }

    @Operation(summary = "Desativar produto (exclusão lógica)",
            security = @SecurityRequirement(name = OpenApiConfig.BEARER))
    @ApiResponse(responseCode = "401", description = "Não autenticado")
    @ApiResponse(responseCode = "403", description = "Restrito a ADMIN")
    @ApiResponse(responseCode = "404", description = "Produto não encontrado")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desativar(@PathVariable UUID id) {
        produtoService.desativar(id);
    }
}
