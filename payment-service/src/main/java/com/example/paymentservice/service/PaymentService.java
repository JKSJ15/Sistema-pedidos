package com.example.paymentservice.service;

import com.example.paymentservice.domain.Payment;
import com.example.paymentservice.domain.PaymentMethod;
import com.example.paymentservice.domain.PaymentStatus;
import com.example.paymentservice.domain.PedidoCanceladoTombstone;
import com.example.paymentservice.dto.CardPaymentRequest;
import com.example.paymentservice.dto.OrderCreatedEvent;
import com.example.paymentservice.dto.PaymentResponse;
import com.example.paymentservice.dto.PaymentResultEvent;
import com.example.paymentservice.exception.InvalidPaymentStatusException;
import com.example.paymentservice.exception.ResourceNotFoundException;
import com.example.paymentservice.messaging.PaymentEventPublisher;
import com.example.paymentservice.repository.PaymentRepository;
import com.example.paymentservice.repository.PedidoCanceladoTombstoneRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.RoundingMode;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    static final String MOTIVO_RECUSA_OPERADORA = "Cartão recusado pela operadora";
    static final String MOTIVO_NUMERO_INVALIDO = "Número de cartão inválido";
    static final String MOTIVO_EXPIRADO = "Cartão expirado";

    private final PaymentRepository paymentRepository;
    private final PedidoCanceladoTombstoneRepository pedidoCanceladoTombstoneRepository;
    private final PixService pixService;
    private final PaymentEventPublisher eventPublisher;

    public boolean existePagamentoParaPedido(UUID pedidoId) {
        return paymentRepository.existsByPedidoId(pedidoId);
    }

    /**
     * Chamado pelo listener. Idempotente: se já existe pagamento para o pedido
     * ou tombstone de cancelamento antecipado, ignora.
     * Lança IllegalArgumentException se o método de pagamento for desconhecido.
     */
    @Transactional
    public void processarPedidoCriado(OrderCreatedEvent event) {
        if (paymentRepository.existsByPedidoId(event.pedidoId())) {
            log.info("Pagamento já existe para pedidoId={}; mensagem ignorada", event.pedidoId());
            return;
        }
        if (pedidoCanceladoTombstoneRepository.existsById(event.pedidoId())) {
            log.info("Pedido cancelado anteriormente (tombstone encontrado); ignorando criação de pagamento para pedidoId={}",
                    event.pedidoId());
            return;
        }

        PaymentMethod metodo = PaymentMethod.valueOf(event.metodoPagamento().trim().toUpperCase(Locale.ROOT));
        Payment payment = Payment.builder()
                .pedidoId(event.pedidoId())
                .usuarioId(event.usuarioId())
                .valor(event.valorTotal().setScale(2, RoundingMode.HALF_UP))
                .metodoPagamento(metodo)
                .status(PaymentStatus.AGUARDANDO_PAGAMENTO)
                .build();

        if (metodo == PaymentMethod.PIX) {
            String txid = pixService.gerarTxid();
            payment.setPixTxid(txid);
            payment.setPixCopiaECola(pixService.gerarCopiaECola(txid, payment.getValor()));
        }
        // Cartão: aguarda o cliente chamar POST /payments/{id}/card

        // flush para que a violação do unique (corrida entre consumidores) estoure aqui
        paymentRepository.saveAndFlush(payment);
        log.info("Pagamento criado: pedidoId={} metodo={}", payment.getPedidoId(), metodo);
    }

    @Transactional
    public void cancelarPorPedido(UUID pedidoId) {
        Optional<Payment> opt = paymentRepository.findByPedidoId(pedidoId);
        if (opt.isEmpty()) {
            // Caso raro: order.cancelled chegou antes do order.created ou o pedido não gerou pagamento
            if (pedidoCanceladoTombstoneRepository.existsById(pedidoId)) {
                log.info("Tombstone já existe para pedidoId={}; cancelamento duplicado ignorado", pedidoId);
                return;
            }
            log.info("Nenhum pagamento encontrado para cancelar; gravando tombstone para pedidoId={}", pedidoId);
            pedidoCanceladoTombstoneRepository.saveAndFlush(new PedidoCanceladoTombstone(pedidoId));
            return;
        }

        Payment payment = buscarComLock(opt.get().getId());
        if (payment.getStatus() == PaymentStatus.AGUARDANDO_PAGAMENTO) {
            payment.setStatus(PaymentStatus.CANCELADO);
            paymentRepository.saveAndFlush(payment);
            log.info("Pagamento cancelado devido ao cancelamento do pedido: pedidoId={} paymentId={}",
                    pedidoId, payment.getId());
            return;
        }

        if (payment.getStatus() == PaymentStatus.APROVADO) {
            log.warn("ATENÇÃO: pedido cancelado mas pagamento já estava APROVADO (estorno manual necessário): pedidoId={} paymentId={}",
                    pedidoId, payment.getId());
        }
    }

    @Transactional(readOnly = true)
    public PaymentResponse buscarPorPedido(UUID pedidoId, UUID usuarioId, boolean isAdmin) {
        Payment payment = paymentRepository.findByPedidoId(pedidoId)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado para o pedido informado"));
        exigirDonoOuAdmin(payment, usuarioId, isAdmin);
        return PaymentResponse.from(payment);
    }

    @Transactional
    public PaymentResponse confirmarPix(UUID id, UUID usuarioId, boolean isAdmin) {
        Payment payment = buscarComLock(id);
        exigirDonoOuAdmin(payment, usuarioId, isAdmin);

        if (payment.getMetodoPagamento() != PaymentMethod.PIX) {
            throw new InvalidPaymentStatusException("O pagamento não é do tipo PIX");
        }
        exigirAguardandoPagamento(payment);

        payment.setStatus(PaymentStatus.APROVADO);
        return finalizar(payment);
    }

    @Transactional
    public PaymentResponse pagarComCartao(UUID id, CardPaymentRequest request, UUID usuarioId, boolean isAdmin) {
        Payment payment = buscarComLock(id);
        exigirDonoOuAdmin(payment, usuarioId, isAdmin);

        if (!payment.getMetodoPagamento().isCartao()) {
            throw new InvalidPaymentStatusException("O pagamento não é do tipo cartão");
        }
        exigirAguardandoPagamento(payment);

        String numero = request.numeroCartao();
        // Persistimos SOMENTE últimos 4 dígitos e bandeira. PAN completo e CVV nunca são gravados.
        payment.setUltimos4Digitos(numero.substring(numero.length() - 4));
        payment.setBandeiraCartao(CardUtils.detectarBandeira(numero));

        Optional<String> motivoRecusa = avaliarCartao(request);
        if (motivoRecusa.isPresent()) {
            payment.setStatus(PaymentStatus.RECUSADO);
            payment.setMotivoRecusa(motivoRecusa.get());
        } else {
            payment.setStatus(PaymentStatus.APROVADO);
        }
        return finalizar(payment);
    }

    /** Simulação de operadora. */
    private Optional<String> avaliarCartao(CardPaymentRequest request) {
        String numero = request.numeroCartao();
        if (numero.endsWith("0000")) {
            return Optional.of(MOTIVO_RECUSA_OPERADORA);
        }
        if (!CardUtils.luhnValido(numero)) {
            return Optional.of(MOTIVO_NUMERO_INVALIDO);
        }
        if (CardUtils.expirado(request.validade())) {
            return Optional.of(MOTIVO_EXPIRADO);
        }
        return Optional.empty();
    }

    private PaymentResponse finalizar(Payment payment) {
        // saveAndFlush: aplica @PreUpdate e devolve atualizadoEm correto na resposta
        Payment salvo = paymentRepository.saveAndFlush(payment);
        eventPublisher.publishResult(new PaymentResultEvent(
                salvo.getId(), salvo.getPedidoId(), salvo.getStatus().name(), salvo.getMotivoRecusa()));
        return PaymentResponse.from(salvo);
    }

    private Payment buscarComLock(UUID id) {
        return paymentRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Pagamento não encontrado"));
    }

    private void exigirDonoOuAdmin(Payment payment, UUID usuarioId, boolean isAdmin) {
        if (!isAdmin && !payment.getUsuarioId().equals(usuarioId)) {
            // Retorna 404 para não vazar se o pagamento existe para outro usuário
            throw new ResourceNotFoundException("Pagamento não encontrado");
        }
    }

    private void exigirAguardandoPagamento(Payment payment) {
        if (payment.getStatus() != PaymentStatus.AGUARDANDO_PAGAMENTO) {
            throw new InvalidPaymentStatusException(
                    "Pagamento não está aguardando pagamento (status atual: " + payment.getStatus() + ")");
        }
    }
}