package com.example.paymentservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.example.paymentservice.config.MessagingProperties;
import com.example.paymentservice.domain.Payment;
import com.example.paymentservice.domain.PaymentMethod;
import com.example.paymentservice.domain.PaymentStatus;
import com.example.paymentservice.dto.CardPaymentRequest;
import com.example.paymentservice.dto.OrderCreatedEvent;
import com.example.paymentservice.dto.PaymentResponse;
import com.example.paymentservice.dto.PaymentResultEvent;
import com.example.paymentservice.exception.InvalidPaymentStatusException;
import com.example.paymentservice.exception.ResourceNotFoundException;
import com.example.paymentservice.messaging.PaymentEventPublisher;
import com.example.paymentservice.repository.PaymentRepository;
import com.example.paymentservice.repository.PedidoCanceladoTombstoneRepository;

/**
 * Usa o PaymentEventPublisher real com um RabbitTemplate mockado, para validar
 * também o exchange e a routing key "payment.completed".
 */
@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    private static final String EXCHANGE = "orders.exchange";
    private static final String ROUTING_KEY = "payment.completed";
    private static final String CARTAO_VALIDO = "4111111111111111";
    private static final String VALIDADE_FUTURA = "12/99";
    private static final String CVV = "987";

    @Mock private PaymentRepository paymentRepository;
    @Mock private PixService pixService;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private PedidoCanceladoTombstoneRepository pedidoCanceladoTombstoneRepository;

    private PaymentService service;

    private final UUID paymentId = UUID.randomUUID();
    private final UUID pedidoId = UUID.randomUUID();
    private final UUID usuarioId = UUID.randomUUID();
    private final UUID outroUsuarioId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        MessagingProperties props = new MessagingProperties(EXCHANGE, "payment.order-created.queue",
                "order.created", ROUTING_KEY, "payment.dlx", "payment.order-created.dlq");
        service = new PaymentService(paymentRepository, pedidoCanceladoTombstoneRepository, pixService,
                new PaymentEventPublisher(rabbitTemplate, props));
    }

    // ---------- processarPedidoCriado ----------

    @Test
    @DisplayName("processar PIX: cria pagamento aguardando, com txid e copia e cola, sem publicar evento")
    void deveCriarPagamentoPix() {
        when(paymentRepository.existsByPedidoId(pedidoId)).thenReturn(false);
        when(pixService.gerarTxid()).thenReturn("txid123");
        when(pixService.gerarCopiaECola("txid123", new BigDecimal("150.00"))).thenReturn("copia-e-cola");

        service.processarPedidoCriado(evento("150", "PIX"));

        Payment salvo = pagamentoSalvo();
        assertThat(salvo.getPedidoId()).isEqualTo(pedidoId);
        assertThat(salvo.getUsuarioId()).isEqualTo(usuarioId);
        assertThat(salvo.getValor()).isEqualTo(new BigDecimal("150.00"));
        assertThat(salvo.getMetodoPagamento()).isEqualTo(PaymentMethod.PIX);
        assertThat(salvo.getStatus()).isEqualTo(PaymentStatus.AGUARDANDO_PAGAMENTO);
        assertThat(salvo.getPixTxid()).isEqualTo("txid123");
        assertThat(salvo.getPixCopiaECola()).isEqualTo("copia-e-cola");
        verifyNoInteractions(rabbitTemplate);
    }

    @ParameterizedTest
    @CsvSource({"CARTAO_CREDITO, CARTAO_CREDITO", "' cartao_debito ', CARTAO_DEBITO"})
    @DisplayName("processar cartão: normaliza o método, arredonda o valor e não gera dados Pix")
    void deveCriarPagamentoCartao(String recebido, PaymentMethod esperado) {
        service.processarPedidoCriado(evento("10.005", recebido));

        Payment salvo = pagamentoSalvo();
        assertThat(salvo.getMetodoPagamento()).isEqualTo(esperado);
        assertThat(salvo.getValor()).isEqualTo(new BigDecimal("10.01"));
        assertThat(salvo.getStatus()).isEqualTo(PaymentStatus.AGUARDANDO_PAGAMENTO);
        assertThat(salvo.getPixTxid()).isNull();
        assertThat(salvo.getPixCopiaECola()).isNull();
        verifyNoInteractions(pixService, rabbitTemplate);
    }

    @Test
    @DisplayName("idempotência: não cria pagamento quando já existe um para o pedidoId")
    void deveIgnorarPedidoQueJaTemPagamento() {
        when(paymentRepository.existsByPedidoId(pedidoId)).thenReturn(true);

        service.processarPedidoCriado(evento("10", "PIX"));

        verify(paymentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(pixService, rabbitTemplate);
    }

    @Test
    @DisplayName("idempotência: o mesmo evento entregue duas vezes gera um único pagamento")
    void deveCriarUmUnicoPagamentoEmReentrega() {
        when(paymentRepository.existsByPedidoId(pedidoId)).thenReturn(false, true);
        OrderCreatedEvent evento = evento("10", "CARTAO_CREDITO");

        service.processarPedidoCriado(evento);
        service.processarPedidoCriado(evento);

        verify(paymentRepository, times(1)).saveAndFlush(any(Payment.class));
    }

    @Test
    @DisplayName("corrida entre consumidores: a violação de unicidade é propagada para o listener")
    void devePropagarViolacaoDeUnicidade() {
        when(paymentRepository.saveAndFlush(any(Payment.class)))
                .thenThrow(new DataIntegrityViolationException("pedido_id duplicado"));

        assertThatThrownBy(() -> service.processarPedidoCriado(evento("10", "CARTAO_CREDITO")))
                .isInstanceOf(DataIntegrityViolationException.class);
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    @DisplayName("método de pagamento desconhecido: lança exceção e não salva")
    void deveRejeitarMetodoDesconhecido() {
        assertThatThrownBy(() -> service.processarPedidoCriado(evento("10", "BOLETO")))
                .isInstanceOf(IllegalArgumentException.class);
        verify(paymentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(pixService, rabbitTemplate);
    }

    // ---------- cancelarPorPedido ----------

    @Test
    @DisplayName("cancelarPorPedido: cancela pagamento que estava AGUARDANDO_PAGAMENTO")
    void deveCancelarPagamentoAguardando() {
        Payment payment = pagamento(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.of(payment));
        when(paymentRepository.findByIdForUpdate(paymentId)).thenReturn(Optional.of(payment));
        salvarDevolvendoOProprio();

        service.cancelarPorPedido(pedidoId);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELADO);
        verify(paymentRepository).saveAndFlush(payment);
        verifyNoInteractions(rabbitTemplate);
    }

    @Test
    @DisplayName("cancelarPorPedido: ignora quando não existe pagamento para o pedido")
    void deveIgnorarCancelamentoQuandoPagamentoNaoExiste() {
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.empty());

        service.cancelarPorPedido(pedidoId);

        verify(paymentRepository, never()).findByIdForUpdate(any());
        verify(paymentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(rabbitTemplate);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"APROVADO", "RECUSADO", "CANCELADO"})
    @DisplayName("cancelarPorPedido: não altera pagamento que não está AGUARDANDO_PAGAMENTO")
    void naoDeveAlterarPagamentoJaFinalizadoOuCancelado(PaymentStatus status) {
        Payment payment = pagamento(PaymentMethod.PIX, status);
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.of(payment));
        when(paymentRepository.findByIdForUpdate(paymentId)).thenReturn(Optional.of(payment));

        service.cancelarPorPedido(pedidoId);

        assertThat(payment.getStatus()).isEqualTo(status);
        verify(paymentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(rabbitTemplate);
    }

    // ---------- consultas ----------

    @ParameterizedTest
    @CsvSource({"true", "false"})
    @DisplayName("existePagamentoParaPedido: delega ao repositório")
    void deveInformarSeExistePagamento(boolean existe) {
        when(paymentRepository.existsByPedidoId(pedidoId)).thenReturn(existe);

        assertThat(service.existePagamentoParaPedido(pedidoId)).isEqualTo(existe);
    }

    @Test
    @DisplayName("buscarPorPedido: retorna o pagamento para o dono")
    void deveBuscarPorPedido() {
        Payment payment = pagamento(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.of(payment));

        assertThat(service.buscarPorPedido(pedidoId, usuarioId, false))
                .isEqualTo(PaymentResponse.from(payment));
    }

    @Test
    @DisplayName("buscarPorPedido: admin pode consultar pagamento de outro usuário")
    void devePermitirAdminBuscarPagamentoDeOutroUsuario() {
        Payment payment = pagamento(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.of(payment));

        assertThat(service.buscarPorPedido(pedidoId, outroUsuarioId, true))
                .isEqualTo(PaymentResponse.from(payment));
    }

    @Test
    @DisplayName("buscarPorPedido: usuário comum não acessa pagamento de outro (404)")
    void deveNegarBuscaDePagamentoAlheio() {
        Payment payment = pagamento(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.of(payment));

        assertThatThrownBy(() -> service.buscarPorPedido(pedidoId, outroUsuarioId, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pagamento não encontrado");
    }

    @Test
    @DisplayName("buscarPorPedido: pagamento não encontrado")
    void deveFalharQuandoNaoHaPagamentoParaOPedido() {
        when(paymentRepository.findByPedidoId(pedidoId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.buscarPorPedido(pedidoId, usuarioId, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pagamento não encontrado para o pedido informado");
    }

    // ---------- confirmarPix ----------

    @Test
    @DisplayName("confirmarPix: aprova, salva e depois publica payment.completed")
    void deveConfirmarPix() {
        Payment payment = existente(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();

        PaymentResponse response = service.confirmarPix(paymentId, usuarioId, false);

        assertThat(response.status()).isEqualTo(PaymentStatus.APROVADO);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.APROVADO);
        InOrder ordem = inOrder(paymentRepository, rabbitTemplate);
        ordem.verify(paymentRepository).saveAndFlush(payment);
        ordem.verify(rabbitTemplate).convertAndSend(EXCHANGE, ROUTING_KEY,
                new PaymentResultEvent(paymentId, pedidoId, "APROVADO", null));
    }

    @Test
    @DisplayName("confirmarPix: com transação ativa, publica somente após o commit")
    void devePublicarSomenteAposCommit() {
        existente(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.confirmarPix(paymentId, usuarioId, false);
            verifyNoInteractions(rabbitTemplate);

            TransactionSynchronizationManager.getSynchronizations()
                    .forEach(TransactionSynchronization::afterCommit);

            verify(rabbitTemplate).convertAndSend(EXCHANGE, ROUTING_KEY,
                    new PaymentResultEvent(paymentId, pedidoId, "APROVADO", null));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("confirmarPix: falha do broker é apenas logada e não desfaz a aprovação")
    void deveManterAprovacaoQuandoBrokerFalha() {
        existente(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();
        doThrow(new AmqpException("indisponível"))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

        PaymentResponse response = service.confirmarPix(paymentId, usuarioId, false);

        assertThat(response.status()).isEqualTo(PaymentStatus.APROVADO);
    }

    @Test
    @DisplayName("confirmarPix: segunda confirmação é bloqueada e não duplica o evento")
    void naoDevePublicarDuasVezes() {
        existente(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();
        service.confirmarPix(paymentId, usuarioId, false);

        assertThatThrownBy(() -> service.confirmarPix(paymentId, usuarioId, false))
                .isInstanceOf(InvalidPaymentStatusException.class);

        verify(paymentRepository, times(1)).saveAndFlush(any(Payment.class));
        verify(rabbitTemplate, times(1)).convertAndSend(EXCHANGE, ROUTING_KEY,
                new PaymentResultEvent(paymentId, pedidoId, "APROVADO", null));
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"APROVADO", "RECUSADO", "CANCELADO"})
    @DisplayName("confirmarPix: bloqueia pagamento já finalizado ou cancelado")
    void deveBloquearPixJaFinalizado(PaymentStatus status) {
        Payment payment = existente(PaymentMethod.PIX, status);

        assertThatThrownBy(() -> service.confirmarPix(paymentId, usuarioId, false))
                .isInstanceOf(InvalidPaymentStatusException.class)
                .hasMessageContaining("status atual: " + status);

        assertInalterado(payment, status);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentMethod.class, names = {"CARTAO_CREDITO", "CARTAO_DEBITO"})
    @DisplayName("confirmarPix: rejeita pagamento de cartão")
    void deveRejeitarConfirmacaoPixDeCartao(PaymentMethod metodo) {
        Payment payment = existente(metodo, PaymentStatus.AGUARDANDO_PAGAMENTO);

        assertThatThrownBy(() -> service.confirmarPix(paymentId, usuarioId, false))
                .isInstanceOf(InvalidPaymentStatusException.class)
                .hasMessage("O pagamento não é do tipo PIX");

        assertInalterado(payment, PaymentStatus.AGUARDANDO_PAGAMENTO);
    }

    @Test
    @DisplayName("confirmarPix: usuário comum não confirma pagamento de outro (404)")
    void deveNegarConfirmacaoPixDeOutroUsuario() {
        Payment payment = existente(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);

        assertThatThrownBy(() -> service.confirmarPix(paymentId, outroUsuarioId, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pagamento não encontrado");

        assertInalterado(payment, PaymentStatus.AGUARDANDO_PAGAMENTO);
    }

    @Test
    @DisplayName("confirmarPix: pagamento não encontrado")
    void deveFalharAoConfirmarPixInexistente() {
        when(paymentRepository.findByIdForUpdate(paymentId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirmarPix(paymentId, usuarioId, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pagamento não encontrado");
        verifyNoInteractions(rabbitTemplate);
    }

    // ---------- pagarComCartao ----------

    @ParameterizedTest
    @CsvSource({
            "CARTAO_CREDITO, 4111111111111111, 1111, Visa",
            "CARTAO_DEBITO, 5555555555554444, 4444, Mastercard",
            "CARTAO_CREDITO, 378282246310005, 0005, American Express"
    })
    @DisplayName("cartão válido: aprova, publica e persiste só bandeira e últimos 4 dígitos")
    void deveAprovarCartaoSemPersistirDadosSensiveis(PaymentMethod metodo, String numero,
                                                     String ultimos4, String bandeira) {
        existente(metodo, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();

        PaymentResponse response = service.pagarComCartao(paymentId, cartao(numero, VALIDADE_FUTURA), usuarioId, false);

        Payment salvo = pagamentoSalvo();
        assertThat(salvo.getStatus()).isEqualTo(PaymentStatus.APROVADO);
        assertThat(salvo.getUltimos4Digitos()).isEqualTo(ultimos4);
        assertThat(salvo.getBandeiraCartao()).isEqualTo(bandeira);
        assertThat(salvo.getMotivoRecusa()).isNull();
        assertSemDadosSensiveis(salvo, numero);
        assertThat(response.toString()).doesNotContain(numero);
        verify(rabbitTemplate).convertAndSend(EXCHANGE, ROUTING_KEY,
                new PaymentResultEvent(paymentId, pedidoId, "APROVADO", null));
    }

    @ParameterizedTest
    @CsvSource({
            "4111111111110000, 12/99, Cartão recusado pela operadora",
            "4111111111110000, 01/20, Cartão recusado pela operadora",
            "4111111111111112, 12/99, Número de cartão inválido",
            "4111111111111111, 01/20, Cartão expirado"
    })
    @DisplayName("cartão recusado: grava o motivo, publica o evento e não persiste dados sensíveis")
    void deveRecusarCartao(String numero, String validade, String motivo) {
        existente(PaymentMethod.CARTAO_CREDITO, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();

        PaymentResponse response = service.pagarComCartao(paymentId, cartao(numero, validade), usuarioId, false);

        Payment salvo = pagamentoSalvo();
        assertThat(salvo.getStatus()).isEqualTo(PaymentStatus.RECUSADO);
        assertThat(salvo.getMotivoRecusa()).isEqualTo(motivo);
        assertThat(salvo.getUltimos4Digitos()).isEqualTo(numero.substring(numero.length() - 4));
        assertThat(salvo.getBandeiraCartao()).isEqualTo("Visa");
        assertSemDadosSensiveis(salvo, numero);
        assertThat(response.motivoRecusa()).isEqualTo(motivo);
        verify(rabbitTemplate).convertAndSend(EXCHANGE, ROUTING_KEY,
                new PaymentResultEvent(paymentId, pedidoId, "RECUSADO", motivo));
    }

    @Test
    @DisplayName("cartão: a validade no mês atual ainda é aceita")
    void deveAceitarCartaoQueVenceNesteMes() {
        existente(PaymentMethod.CARTAO_CREDITO, PaymentStatus.AGUARDANDO_PAGAMENTO);
        salvarDevolvendoOProprio();
        String mesAtual = YearMonth.now().format(DateTimeFormatter.ofPattern("MM/yy"));

        PaymentResponse response = service.pagarComCartao(paymentId, cartao(CARTAO_VALIDO, mesAtual), usuarioId, false);

        assertThat(response.status()).isEqualTo(PaymentStatus.APROVADO);
    }

    @ParameterizedTest
    @EnumSource(value = PaymentStatus.class, names = {"APROVADO", "RECUSADO", "CANCELADO"})
    @DisplayName("cartão: bloqueia pagamento já finalizado ou cancelado sem alterar dados nem publicar")
    void deveBloquearCartaoJaFinalizado(PaymentStatus status) {
        Payment payment = existente(PaymentMethod.CARTAO_CREDITO, status);

        assertThatThrownBy(() -> service.pagarComCartao(paymentId, cartao(CARTAO_VALIDO, VALIDADE_FUTURA), usuarioId, false))
                .isInstanceOf(InvalidPaymentStatusException.class)
                .hasMessageContaining("status atual: " + status);

        assertInalterado(payment, status);
    }

    @Test
    @DisplayName("cartão: rejeita pagamento do tipo PIX")
    void deveRejeitarCartaoEmPagamentoPix() {
        Payment payment = existente(PaymentMethod.PIX, PaymentStatus.AGUARDANDO_PAGAMENTO);

        assertThatThrownBy(() -> service.pagarComCartao(paymentId, cartao(CARTAO_VALIDO, VALIDADE_FUTURA), usuarioId, false))
                .isInstanceOf(InvalidPaymentStatusException.class)
                .hasMessage("O pagamento não é do tipo cartão");

        assertInalterado(payment, PaymentStatus.AGUARDANDO_PAGAMENTO);
    }

    @Test
    @DisplayName("cartão: usuário comum não paga pagamento de outro (404)")
    void deveNegarPagamentoCartaoDeOutroUsuario() {
        Payment payment = existente(PaymentMethod.CARTAO_CREDITO, PaymentStatus.AGUARDANDO_PAGAMENTO);

        assertThatThrownBy(() -> service.pagarComCartao(paymentId, cartao(CARTAO_VALIDO, VALIDADE_FUTURA), outroUsuarioId, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pagamento não encontrado");

        assertInalterado(payment, PaymentStatus.AGUARDANDO_PAGAMENTO);
    }

    @Test
    @DisplayName("cartão: pagamento não encontrado")
    void deveFalharAoPagarPagamentoInexistente() {
        when(paymentRepository.findByIdForUpdate(paymentId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.pagarComCartao(paymentId, cartao(CARTAO_VALIDO, VALIDADE_FUTURA), usuarioId, false))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Pagamento não encontrado");
        verifyNoInteractions(rabbitTemplate);
    }

    // ---------- apoio ----------

    private OrderCreatedEvent evento(String valor, String metodo) {
        return new OrderCreatedEvent(pedidoId, usuarioId, new BigDecimal(valor), metodo);
    }

    private static CardPaymentRequest cartao(String numero, String validade) {
        return new CardPaymentRequest(numero, "Ana Silva", validade, CVV);
    }

    private Payment pagamento(PaymentMethod metodo, PaymentStatus status) {
        return Payment.builder()
                .id(paymentId)
                .pedidoId(pedidoId)
                .usuarioId(usuarioId)
                .valor(new BigDecimal("100.00"))
                .metodoPagamento(metodo)
                .status(status)
                .build();
    }

    private Payment existente(PaymentMethod metodo, PaymentStatus status) {
        Payment payment = pagamento(metodo, status);
        when(paymentRepository.findByIdForUpdate(paymentId)).thenReturn(Optional.of(payment));
        return payment;
    }

    private void salvarDevolvendoOProprio() {
        when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(i -> i.getArgument(0));
    }

    private Payment pagamentoSalvo() {
        ArgumentCaptor<Payment> captor = ArgumentCaptor.forClass(Payment.class);
        verify(paymentRepository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private void assertInalterado(Payment payment, PaymentStatus status) {
        assertThat(payment.getStatus()).isEqualTo(status);
        assertThat(payment.getUltimos4Digitos()).isNull();
        assertThat(payment.getBandeiraCartao()).isNull();
        verify(paymentRepository, never()).saveAndFlush(any());
        verifyNoInteractions(rabbitTemplate);
    }

    /** Percorre todos os campos de texto, inclusive os que forem adicionados no futuro. */
    private static void assertSemDadosSensiveis(Payment payment, String numero) {
        for (Field field : Payment.class.getDeclaredFields()) {
            if (field.getType() != String.class) {
                continue;
            }
            field.setAccessible(true);
            try {
                String valor = (String) field.get(payment);
                if (valor != null) {
                    assertThat(valor).as(field.getName()).doesNotContain(numero, CVV);
                }
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
    }
}