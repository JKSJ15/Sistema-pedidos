package com.example.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import com.example.orderservice.domain.ItemPedido;
import com.example.orderservice.domain.PaymentMethod;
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

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

@ExtendWith(MockitoExtension.class)
class PedidoServiceTest {

    @Mock private PedidoRepository pedidoRepository;
    @Mock private ProdutoRepository produtoRepository;
    @Mock private UsuarioRepository usuarioRepository;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private PedidoService service;

    @Captor private ArgumentCaptor<Collection<UUID>> idsCaptor;
    @Captor private ArgumentCaptor<Pedido> pedidoCaptor;
    @Captor private ArgumentCaptor<OrderCreatedEvent> eventoCaptor;

    private final UUID usuarioId = UUID.randomUUID();
    private final UUID pedidoId = UUID.randomUUID();

    // ---------- criar ----------

    @Test
    @DisplayName("criar: consolida itens repetidos, ordena IDs para lock, calcula total no servidor, reserva estoque e publica o evento")
    void deveCriarPedido() {
        // Arrange
        Produto teclado = produto("Teclado", "100.00", 10);
        Produto mouse = produto("Mouse", "25.50", 5);
        Usuario usuario = usuario(0);
        LocalDateTime criadoEm = LocalDateTime.now();
        when(produtoRepository.findAtivosByIdInForUpdate(anyCollection())).thenReturn(List.of(teclado, mouse));
        when(usuarioRepository.getReferenceById(usuarioId)).thenReturn(usuario);
        when(pedidoRepository.save(any(Pedido.class))).thenAnswer(invocation -> {
            Pedido salvo = invocation.getArgument(0);
            salvo.setId(pedidoId);       // simula o que o JPA faria
            salvo.setCriadoEm(criadoEm);
            return salvo;
        });
        PedidoRequest request = new PedidoRequest(List.of(
                new ItemPedidoRequest(teclado.getId(), 2),
                new ItemPedidoRequest(mouse.getId(), 1),
                new ItemPedidoRequest(teclado.getId(), 3)), PaymentMethod.PIX);

        // Act
        PedidoResponse response = service.criar(usuarioId, request);

        // Assert
        verify(produtoRepository).findAtivosByIdInForUpdate(idsCaptor.capture());
        List<UUID> esperados = Stream.of(teclado.getId(), mouse.getId()).sorted().toList();
        assertThat(idsCaptor.getValue()).containsExactlyElementsOf(esperados);

        verify(pedidoRepository).save(pedidoCaptor.capture());
        Pedido salvo = pedidoCaptor.getValue();
        assertThat(salvo.getUsuario()).isSameAs(usuario);
        assertThat(salvo.getStatus()).isEqualTo(StatusPedido.PENDENTE);
        assertThat(salvo.getPaymentMethod()).isEqualTo(PaymentMethod.PIX);
        assertThat(salvo.getValorTotal()).isEqualByComparingTo("525.50");
        assertThat(salvo.getItens())
                .extracting(ItemPedido::getProduto, ItemPedido::getQuantidade, ItemPedido::getPrecoUnitario)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(teclado, 5, teclado.getPreco()),
                        org.assertj.core.groups.Tuple.tuple(mouse, 1, mouse.getPreco()));
        assertThat(salvo.getItens()).allSatisfy(item -> assertThat(item.getPedido()).isSameAs(salvo));

        assertThat(teclado.getQuantidadeEstoque()).isEqualTo(5);
        assertThat(mouse.getQuantidadeEstoque()).isEqualTo(4);

        InOrder ordem = inOrder(pedidoRepository, usuarioRepository, eventPublisher);
        ordem.verify(pedidoRepository).save(salvo);
        ordem.verify(usuarioRepository).registrarCriacao(usuarioId);
        ordem.verify(eventPublisher).publishEvent(eventoCaptor.capture());
        assertThat(eventoCaptor.getValue())
                .isEqualTo(new OrderCreatedEvent(pedidoId, usuarioId, salvo.getValorTotal(), "PIX"));

        assertThat(response.id()).isEqualTo(pedidoId);
        assertThat(response.status()).isEqualTo(StatusPedido.PENDENTE);
        assertThat(response.criadoEm()).isEqualTo(criadoEm);
        assertThat(response.valorTotal()).isEqualByComparingTo("525.50");
        assertThat(response.itens()).hasSize(2);
    }

    @Test
    @DisplayName("criar: permite comprar exatamente todo o estoque")
    void deveReservarTodoOEstoque() {
        Produto produto = produto("Monitor", "900.00", 3);
        when(produtoRepository.findAtivosByIdInForUpdate(anyCollection())).thenReturn(List.of(produto));
        when(usuarioRepository.getReferenceById(usuarioId)).thenReturn(usuario(0));

        service.criar(usuarioId, pedidoDe(produto.getId(), 3));

        assertThat(produto.getQuantidadeEstoque()).isZero();
        verify(usuarioRepository).registrarCriacao(usuarioId);
    }

    @Test
    @DisplayName("criar: falha quando as quantidades consolidadas excedem o estoque")
    void deveLancarExcecaoQuandoEstoqueInsuficiente() {
        // Arrange: cada linha cabe no estoque, mas a soma não
        Produto produto = produto("Monitor", "900.00", 3);
        Usuario usuario = usuario(0);
        when(produtoRepository.findAtivosByIdInForUpdate(anyCollection())).thenReturn(List.of(produto));
        when(usuarioRepository.getReferenceById(usuarioId)).thenReturn(usuario);
        PedidoRequest request = new PedidoRequest(List.of(
                new ItemPedidoRequest(produto.getId(), 2),
                new ItemPedidoRequest(produto.getId(), 2)), PaymentMethod.PIX);

        // Act / Assert
        assertThatThrownBy(() -> service.criar(usuarioId, request))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessage("Estoque insuficiente para 'Monitor': disponível 3, solicitado 4");
        assertThat(produto.getQuantidadeEstoque()).isEqualTo(3);
        verifyNoInteractions(pedidoRepository, eventPublisher);
    }

    @Test
    @DisplayName("criar: falha quando o produto não existe ou está inativo")
    void deveLancarExcecaoQuandoProdutoNaoEncontrado() {
        UUID produtoId = UUID.randomUUID();
        when(produtoRepository.findAtivosByIdInForUpdate(anyCollection())).thenReturn(List.of());
        when(usuarioRepository.getReferenceById(usuarioId)).thenReturn(usuario(0));

        assertThatThrownBy(() -> service.criar(usuarioId, pedidoDe(produtoId, 1)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Produto não encontrado ou inativo: " + produtoId);
        verifyNoInteractions(pedidoRepository, eventPublisher);
    }

    @Test
    @DisplayName("criar: propaga exceção na publicação do evento interno")
    void devePropagarFalhaNaPublicacao() {
        Produto produto = produto("Mouse", "25.50", 5);
        Usuario usuario = usuario(0);
        when(produtoRepository.findAtivosByIdInForUpdate(anyCollection())).thenReturn(List.of(produto));
        when(usuarioRepository.getReferenceById(usuarioId)).thenReturn(usuario);
        doThrow(new RuntimeException("falha ao publicar evento"))
                .when(eventPublisher).publishEvent(any(OrderCreatedEvent.class));

        assertThatThrownBy(() -> service.criar(usuarioId, pedidoDe(produto.getId(), 1)))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("falha ao publicar evento");
    }

    @Test
    @DisplayName("PedidoRequest: lista de itens vazia é rejeitada pelo Bean Validation")
    void deveRejeitarPedidoVazio() {
        // O service não valida isso: a regra está no DTO (@NotEmpty)
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            var violacoes = factory.getValidator().validate(new PedidoRequest(List.of(), PaymentMethod.PIX));

            assertThat(violacoes)
                    .extracting(v -> v.getPropertyPath().toString(), v -> v.getMessage())
                    .containsExactly(org.assertj.core.groups.Tuple.tuple(
                            "itens", "O pedido deve conter ao menos um item"));
        }
    }

    // ---------- cancelar ----------

    @Test
    @DisplayName("cancelar: dentro de 24h estorna o estoque, muda o status, atualiza contadores atomicamente e publica evento")
    void deveCancelarDentroDoPrazo() {
        Produto produto = produto("Teclado", "100.00", 3);
        Usuario usuario = usuario(1);
        Pedido pedido = pedido(usuario, StatusPedido.PENDENTE, LocalDateTime.now().minusHours(23), produto, 2);
        when(pedidoRepository.findByIdAndUsuarioIdForUpdate(pedidoId, usuarioId)).thenReturn(Optional.of(pedido));
        when(produtoRepository.findAllByIdInForUpdate(List.of(produto.getId()))).thenReturn(List.of(produto));

        PedidoResponse response = service.cancelar(pedidoId, usuarioId);

        assertThat(response.status()).isEqualTo(StatusPedido.CANCELADO);
        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.CANCELADO);
        assertThat(produto.getQuantidadeEstoque()).isEqualTo(5);
        verify(usuarioRepository).registrarCancelamento(usuarioId);
        verify(eventPublisher).publishEvent(new OrderCancelledEvent(pedidoId));
    }

    @Test
    @DisplayName("cancelar: ignora o estorno de um produto que não foi retornado pelo repositório")
    void deveCancelarMesmoSemOProduto() {
        Produto produto = produto("Removido", "10.00", 3);
        Pedido pedido = pedido(usuario(1), StatusPedido.PENDENTE, LocalDateTime.now(), produto, 2);
        when(pedidoRepository.findByIdAndUsuarioIdForUpdate(pedidoId, usuarioId)).thenReturn(Optional.of(pedido));
        when(produtoRepository.findAllByIdInForUpdate(List.of(produto.getId()))).thenReturn(List.of());

        service.cancelar(pedidoId, usuarioId);

        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.CANCELADO);
        assertThat(produto.getQuantidadeEstoque()).isEqualTo(3);
        verify(usuarioRepository).registrarCancelamento(usuarioId);
        verify(eventPublisher).publishEvent(new OrderCancelledEvent(pedidoId));
    }

    @Test
    @DisplayName("cancelar: bloqueia após 24h sem estornar estoque")
    void deveBloquearCancelamentoAposPrazo() {
        Produto produto = produto("Teclado", "100.00", 3);
        Usuario usuario = usuario(1);
        Pedido pedido = pedido(usuario, StatusPedido.PENDENTE, LocalDateTime.now().minusHours(25), produto, 2);
        when(pedidoRepository.findByIdAndUsuarioIdForUpdate(pedidoId, usuarioId)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> service.cancelar(pedidoId, usuarioId))
                .isInstanceOf(OrderTimeBeforeOneDayException.class)
                .hasMessage("Pedidos só podem ser cancelados dentro de 24 horas após a criação");
        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.PENDENTE);
        assertThat(produto.getQuantidadeEstoque()).isEqualTo(3);
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository, eventPublisher);
    }

    @ParameterizedTest
    @EnumSource(value = StatusPedido.class, names = {"PAGO", "CANCELADO"})
    @DisplayName("cancelar: só permite pedidos PENDENTES")
    void deveBloquearCancelamentoForaDoStatusPermitido(StatusPedido status) {
        Pedido pedido = pedido(usuario(0), status, LocalDateTime.now(), produto("Mouse", "10.00", 3), 1);
        when(pedidoRepository.findByIdAndUsuarioIdForUpdate(pedidoId, usuarioId)).thenReturn(Optional.of(pedido));

        assertThatThrownBy(() -> service.cancelar(pedidoId, usuarioId))
                .isInstanceOf(InvalidOrderStatusException.class)
                .hasMessageContaining("status atual: " + status);
        assertThat(pedido.getStatus()).isEqualTo(status);
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository, eventPublisher);
    }

    @Test
    @DisplayName("cancelar: pedido inexistente ou de outro usuário")
    void deveFalharAoCancelarPedidoNaoEncontrado() {
        when(pedidoRepository.findByIdAndUsuarioIdForUpdate(pedidoId, usuarioId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancelar(pedidoId, usuarioId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pedido não encontrado");
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository, eventPublisher);
    }

    // ---------- atualizarStatusPorPagamento ----------

    @ParameterizedTest
    @ValueSource(strings = {"APROVADO", "aprovado"})
    @DisplayName("pagamento APROVADO: PENDENTE vira PAGO sem mexer no estoque")
    void deveMarcarComoPago(String statusPagamento) {
        Usuario usuario = usuario(1);
        Pedido pedido = pedido(usuario, StatusPedido.PENDENTE, LocalDateTime.now(), produto("Mouse", "10.00", 3), 1);
        when(pedidoRepository.findByIdForUpdate(pedidoId)).thenReturn(Optional.of(pedido));

        service.atualizarStatusPorPagamento(pedidoId, statusPagamento);

        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.PAGO);
        verify(usuarioRepository).registrarPagamento(usuarioId);
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"RECUSADO", "recusado"})
    @DisplayName("pagamento RECUSADO: cancela e estorna o estoque")
    void deveCancelarEEstornarQuandoRecusado(String statusPagamento) {
        Produto produto = produto("Mouse", "10.00", 3);
        Usuario usuario = usuario(1);
        Pedido pedido = pedido(usuario, StatusPedido.PENDENTE, LocalDateTime.now(), produto, 2);
        when(pedidoRepository.findByIdForUpdate(pedidoId)).thenReturn(Optional.of(pedido));
        when(produtoRepository.findAllByIdInForUpdate(List.of(produto.getId()))).thenReturn(List.of(produto));

        service.atualizarStatusPorPagamento(pedidoId, statusPagamento);

        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.CANCELADO);
        assertThat(produto.getQuantidadeEstoque()).isEqualTo(5);
        verify(usuarioRepository).registrarCancelamento(usuarioId);
        verify(usuarioRepository, never()).registrarPagamento(any());
    }

    @Test
    @DisplayName("idempotência: a mesma recusa entregue duas vezes estorna o estoque uma única vez")
    void deveEstornarUmaUnicaVezEmReentrega() {
        Produto produto = produto("Mouse", "10.00", 3);
        Usuario usuario = usuario(1);
        Pedido pedido = pedido(usuario, StatusPedido.PENDENTE, LocalDateTime.now(), produto, 2);
        when(pedidoRepository.findByIdForUpdate(pedidoId)).thenReturn(Optional.of(pedido));
        when(produtoRepository.findAllByIdInForUpdate(List.of(produto.getId()))).thenReturn(List.of(produto));

        service.atualizarStatusPorPagamento(pedidoId, "RECUSADO");
        service.atualizarStatusPorPagamento(pedidoId, "RECUSADO");

        assertThat(produto.getQuantidadeEstoque()).isEqualTo(5);
        verify(usuarioRepository).registrarCancelamento(usuarioId);
        verify(produtoRepository).findAllByIdInForUpdate(List.of(produto.getId()));
    }

    @ParameterizedTest
    @EnumSource(value = StatusPedido.class, names = {"PAGO", "CANCELADO"})
    @DisplayName("idempotência: pedido já processado é ignorado")
    void deveIgnorarPedidoJaProcessado(StatusPedido status) {
        Usuario usuario = usuario(0);
        Pedido pedido = pedido(usuario, status, LocalDateTime.now(), produto("Mouse", "10.00", 3), 1);
        when(pedidoRepository.findByIdForUpdate(pedidoId)).thenReturn(Optional.of(pedido));

        service.atualizarStatusPorPagamento(pedidoId, "APROVADO");
        service.atualizarStatusPorPagamento(pedidoId, "RECUSADO");

        assertThat(pedido.getStatus()).isEqualTo(status);
        verify(usuarioRepository, never()).registrarPagamento(any());
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "PROCESSANDO"})
    @DisplayName("status de pagamento desconhecido não altera nada")
    void deveIgnorarStatusDesconhecido(String statusPagamento) {
        Usuario usuario = usuario(1);
        Pedido pedido = pedido(usuario, StatusPedido.PENDENTE, LocalDateTime.now(), produto("Mouse", "10.00", 3), 1);
        when(pedidoRepository.findByIdForUpdate(pedidoId)).thenReturn(Optional.of(pedido));

        service.atualizarStatusPorPagamento(pedidoId, statusPagamento);

        assertThat(pedido.getStatus()).isEqualTo(StatusPedido.PENDENTE);
        verify(usuarioRepository, never()).registrarPagamento(any());
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository);
    }

    @Test
    @DisplayName("pagamento de pedido inexistente lança exceção")
    void deveFalharQuandoPedidoDoPagamentoNaoExiste() {
        when(pedidoRepository.findByIdForUpdate(pedidoId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.atualizarStatusPorPagamento(pedidoId, "APROVADO"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pedido não encontrado: " + pedidoId);
        verify(usuarioRepository, never()).registrarPagamento(any());
        verify(usuarioRepository, never()).registrarCancelamento(any());
        verifyNoInteractions(produtoRepository);
    }

    // ---------- consultas ----------

    @Test
    @DisplayName("listarDoUsuario: converte a página de pedidos")
    void deveListarPedidosDoUsuario() {
        Pageable pageable = PageRequest.of(0, 10);
        Pedido pedido = pedido(usuario(1), StatusPedido.PENDENTE, LocalDateTime.now(), produto("Mouse", "10.00", 3), 2);
        when(pedidoRepository.findByUsuarioId(usuarioId, pageable))
                .thenReturn(new PageImpl<>(List.of(pedido), pageable, 1));

        Page<PedidoResponse> pagina = service.listarDoUsuario(usuarioId, pageable);

        assertThat(pagina.getTotalElements()).isEqualTo(1);
        assertThat(pagina.getContent()).containsExactly(PedidoResponse.from(pedido));
    }

    @Test
    @DisplayName("buscarDoUsuario: retorna o pedido do próprio usuário sem lock")
    void deveBuscarPedidoDoUsuario() {
        Pedido pedido = pedido(usuario(1), StatusPedido.PENDENTE, LocalDateTime.now(), produto("Mouse", "10.00", 3), 2);
        when(pedidoRepository.findByIdAndUsuarioId(pedidoId, usuarioId)).thenReturn(Optional.of(pedido));

        assertThat(service.buscarDoUsuario(pedidoId, usuarioId)).isEqualTo(PedidoResponse.from(pedido));
        verify(pedidoRepository, never()).findByIdAndUsuarioIdForUpdate(any(), any());
        verify(pedidoRepository, never()).findByIdForUpdate(pedidoId);
    }

    @Test
    @DisplayName("buscarDoUsuario: pedido não encontrado")
    void deveFalharAoBuscarPedidoNaoEncontrado() {
        when(pedidoRepository.findByIdAndUsuarioId(pedidoId, usuarioId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarDoUsuario(pedidoId, usuarioId))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    // ---------- fixtures ----------

    private static Produto produto(String nome, String preco, int estoque) {
        return Produto.builder()
                .id(UUID.randomUUID())
                .nome(nome)
                .preco(new BigDecimal(preco))
                .quantidadeEstoque(estoque)
                .build();
    }

    private Usuario usuario(int pendentes) {
        return Usuario.builder().id(usuarioId).pedidosPendentes(pendentes).build();
    }

    private static PedidoRequest pedidoDe(UUID produtoId, int quantidade) {
        return new PedidoRequest(List.of(new ItemPedidoRequest(produtoId, quantidade)), PaymentMethod.PIX);
    }

    private Pedido pedido(Usuario usuario, StatusPedido status, LocalDateTime criadoEm,
                          Produto produto, int quantidade) {
        Pedido pedido = Pedido.builder()
                .id(pedidoId)
                .usuario(usuario)
                .status(status)
                .paymentMethod(PaymentMethod.PIX)
                .criadoEm(criadoEm)
                .valorTotal(produto.getPreco().multiply(BigDecimal.valueOf(quantidade)))
                .build();
        pedido.adicionarItem(ItemPedido.builder()
                .produto(produto)
                .quantidade(quantidade)
                .precoUnitario(produto.getPreco())
                .build());
        return pedido;
    }
}