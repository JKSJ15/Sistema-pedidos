package com.example.orderservice.service;

import com.example.orderservice.config.CacheConfig;
import com.example.orderservice.domain.ItemPedido;
import com.example.orderservice.domain.Pedido;
import com.example.orderservice.domain.Produto;
import com.example.orderservice.domain.StatusPedido;
import com.example.orderservice.domain.Usuario;
import com.example.orderservice.dto.ItemPedidoRequest;
import com.example.orderservice.dto.OrderCancelledEvent;
import com.example.orderservice.dto.OrderCreatedEvent;
import com.example.orderservice.dto.PedidoRequest;
import com.example.orderservice.dto.PedidoResponse;
import com.example.orderservice.exception.InsufficientStockException;
import com.example.orderservice.exception.InvalidOrderStatusException;
import com.example.orderservice.exception.OrderTimeBeforeOneDayException;
import com.example.orderservice.exception.ResourceNotFoundException;
import com.example.orderservice.repository.PedidoRepository;
import com.example.orderservice.repository.ProdutoRepository;
import com.example.orderservice.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PedidoService {

    private final PedidoRepository pedidoRepository;
    private final ProdutoRepository produtoRepository;
    private final UsuarioRepository usuarioRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.PRODUTO, CacheConfig.PRODUTOS}, allEntries = true)
    public PedidoResponse criar(UUID usuarioId, PedidoRequest request) {
        Map<UUID, Integer> quantidades = request.itens().stream()
                .collect(Collectors.toMap(
                        ItemPedidoRequest::produtoId,
                        ItemPedidoRequest::quantidade,
                        Integer::sum,
                        LinkedHashMap::new));

        Map<UUID, Produto> produtos = produtoRepository
                .findAtivosByIdInForUpdate(quantidades.keySet()).stream()
                .collect(Collectors.toMap(Produto::getId, Function.identity()));

        Usuario usuario = usuarioRepository.getReferenceById(usuarioId);

        Pedido pedido = Pedido.builder()
                .usuario(usuario)
                .status(StatusPedido.PENDENTE)
                .paymentMethod(request.metodoPagamento())
                .build();

        BigDecimal total = BigDecimal.ZERO;

        for (Map.Entry<UUID, Integer> entry : quantidades.entrySet()) {
            Produto produto = produtos.get(entry.getKey());
            if (produto == null) {
                throw new ResourceNotFoundException("Produto não encontrado ou inativo: " + entry.getKey());
            }

            int solicitado = entry.getValue();
            if (produto.getQuantidadeEstoque() < solicitado) {
                throw new InsufficientStockException(produto.getNome(), produto.getQuantidadeEstoque(), solicitado);
            }
            produto.setQuantidadeEstoque(produto.getQuantidadeEstoque() - solicitado);

            pedido.adicionarItem(ItemPedido.builder()
                    .produto(produto)
                    .quantidade(solicitado)
                    .precoUnitario(produto.getPreco())
                    .build());

            total = total.add(produto.getPreco().multiply(BigDecimal.valueOf(solicitado)));
        }

        pedido.setValorTotal(total);
        pedidoRepository.save(pedido);

        usuario.setPedidosTotais(usuario.getPedidosTotais() + 1);
        usuario.setPedidosPendentes(usuario.getPedidosPendentes() + 1);

        // Só será enviado ao RabbitMQ após o commit (ver OrderEventPublisher)
        eventPublisher.publishEvent(new OrderCreatedEvent(
                pedido.getId(),
                pedido.getUsuario().getId(),
                pedido.getValorTotal(),
                pedido.getPaymentMethod().name()
        ));

        return PedidoResponse.from(pedido);
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.PRODUTO, CacheConfig.PRODUTOS}, allEntries = true)
    public PedidoResponse cancelar(UUID pedidoId, UUID usuarioId) {
        Pedido pedido = pedidoRepository.findByIdAndUsuarioIdForUpdate(pedidoId, usuarioId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido não encontrado"));

        if (pedido.getStatus() != StatusPedido.PENDENTE) {
            throw new InvalidOrderStatusException(
                    "Apenas pedidos PENDENTES podem ser cancelados (status atual: " + pedido.getStatus() + ")");
        }
        if (pedido.getCriadoEm().plusDays(1).isBefore(LocalDateTime.now())) {
            throw new OrderTimeBeforeOneDayException("Pedidos só podem ser cancelados dentro de 24 horas após a criação");
        }

        List<UUID> produtoIds = pedido.getItens().stream()
                .map(item -> item.getProduto().getId())
                .distinct()
                .toList();

        Map<UUID, Produto> produtosLocked = produtoRepository.findAllByIdInForUpdate(produtoIds).stream()
                .collect(Collectors.toMap(Produto::getId, Function.identity()));

        for (ItemPedido item : pedido.getItens()) {
            Produto produto = produtosLocked.get(item.getProduto().getId());
            if (produto != null) {
                produto.setQuantidadeEstoque(produto.getQuantidadeEstoque() + item.getQuantidade());
            }
        }

        pedido.setStatus(StatusPedido.CANCELADO);
        Usuario usuario = pedido.getUsuario();
        usuario.setPedidosPendentes(usuario.getPedidosPendentes() - 1);
        usuario.setPedidosCancelados(usuario.getPedidosCancelados() + 1);

        eventPublisher.publishEvent(new OrderCancelledEvent(pedido.getId()));

        return PedidoResponse.from(pedido);
    }

    @Transactional(readOnly = true)
    public Page<PedidoResponse> listarDoUsuario(UUID usuarioId, Pageable pageable) {
        return pedidoRepository.findByUsuarioId(usuarioId, pageable).map(PedidoResponse::from);
    }

    @Transactional(readOnly = true)
    public PedidoResponse buscarDoUsuario(UUID pedidoId, UUID usuarioId) {
        return pedidoRepository.findByIdAndUsuarioId(pedidoId, usuarioId)
                .map(PedidoResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido não encontrado"));
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.PRODUTO, CacheConfig.PRODUTOS}, allEntries = true,
            condition = "'RECUSADO'.equalsIgnoreCase(#statusPagamento)") // só a recusa devolve estoque
    public void atualizarStatusPorPagamento(UUID pedidoId, String statusPagamento) {
        Pedido pedido = pedidoRepository.findByIdForUpdate(pedidoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pedido não encontrado: " + pedidoId));
        Usuario usuario = pedido.getUsuario();

        // Idempotência: se o pedido já saiu de PENDENTE (ex: reentrega do RabbitMQ), ignora
        if (pedido.getStatus() != StatusPedido.PENDENTE) {
            return;
        }

        if ("APROVADO".equalsIgnoreCase(statusPagamento)) {
            pedido.setStatus(StatusPedido.PAGO);
            usuario.setPedidosPendentes(usuario.getPedidosPendentes() - 1);
            usuario.setPedidosPagos(usuario.getPedidosPagos() + 1);
            return;
        }

        if ("RECUSADO".equalsIgnoreCase(statusPagamento)) {
            List<UUID> produtoIds = pedido.getItens().stream()
                    .map(item -> item.getProduto().getId())
                    .distinct()
                    .toList();

            Map<UUID, Produto> produtosLocked = produtoRepository.findAllByIdInForUpdate(produtoIds).stream()
                    .collect(Collectors.toMap(Produto::getId, Function.identity()));

            for (ItemPedido item : pedido.getItens()) {
                Produto produto = produtosLocked.get(item.getProduto().getId());
                if (produto != null) {
                    produto.setQuantidadeEstoque(produto.getQuantidadeEstoque() + item.getQuantidade());
                }
            }
            usuario.setPedidosPendentes(usuario.getPedidosPendentes() - 1);
            usuario.setPedidosCancelados(usuario.getPedidosCancelados() + 1);
            pedido.setStatus(StatusPedido.CANCELADO);
        }
    }
}