package com.example.orderservice.service;

import com.example.orderservice.config.CacheConfig;
import com.example.orderservice.domain.Produto;
import com.example.orderservice.dto.ProdutoRequest;
import com.example.orderservice.dto.ProdutoResponse;
import com.example.orderservice.exception.ResourceNotFoundException;
import com.example.orderservice.repository.ProdutoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProdutoService {

    private final ProdutoRepository produtoRepository;

    public Page<ProdutoResponse> listarAtivos(Pageable pageable) {
        return produtoRepository.findByAtivoTrue(pageable).map(ProdutoResponse::from);
    }

    @Cacheable(cacheNames = CacheConfig.PRODUTO, key = "#id")
    public ProdutoResponse buscarAtivo(UUID id) {
        return produtoRepository.findByIdAndAtivoTrue(id)
                .map(ProdutoResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Produto não encontrado"));
    }

    @Transactional
    @CacheEvict(cacheNames = CacheConfig.PRODUTOS, allEntries = true)
    public ProdutoResponse criar(ProdutoRequest request) {
        Produto produto = Produto.builder()
                .nome(request.nome().trim())
                .descricao(request.descricao() != null ? request.descricao().trim() : null)
                .preco(request.preco())
                .quantidadeEstoque(request.quantidadeEstoque())
                .ativo(request.ativo() == null || request.ativo())
                .build();
        return ProdutoResponse.from(produtoRepository.save(produto));
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUTO, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.PRODUTOS, allEntries = true)
    })
    public ProdutoResponse atualizar(UUID id, ProdutoRequest request) {
        Produto produto = produtoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Produto não encontrado"));

        produto.setNome(request.nome().trim());
        produto.setDescricao(request.descricao() != null ? request.descricao().trim() : null);
        produto.setPreco(request.preco());
        produto.setQuantidadeEstoque(request.quantidadeEstoque());
        if (request.ativo() != null) {
            produto.setAtivo(request.ativo());
        }
        return ProdutoResponse.from(produto);
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUTO, key = "#id"),
            @CacheEvict(cacheNames = CacheConfig.PRODUTOS, allEntries = true)
    })
    public void desativar(UUID id) {
        Produto produto = produtoRepository.findByIdAndAtivoTrue(id)
                .orElseThrow(() -> new ResourceNotFoundException("Produto não encontrado"));
        produto.setAtivo(false);
    }
}
