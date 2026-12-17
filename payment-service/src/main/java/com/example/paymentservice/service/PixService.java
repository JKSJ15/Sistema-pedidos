package com.example.paymentservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Gera dados Pix SIMULADOS. O "copia e cola" segue a estrutura TLV do BR Code (com CRC16),
 * mas não é registrado em nenhum PSP: serve apenas para desenvolvimento.
 */
@Service
public class PixService {

    private final String chave;
    private final String recebedorNome;
    private final String recebedorCidade;

    public PixService(@Value("${app.pix.chave}") String chave,
                      @Value("${app.pix.recebedor-nome}") String recebedorNome,
                      @Value("${app.pix.recebedor-cidade}") String recebedorCidade) {
        this.chave = chave;
        this.recebedorNome = recebedorNome;
        this.recebedorCidade = recebedorCidade;
    }

    /** 32 caracteres alfanuméricos (o txid do Pix aceita de 26 a 35). */
    public String gerarTxid() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    public String gerarCopiaECola(String txid, BigDecimal valor) {
        String contaRecebedor = tlv("00", "br.gov.bcb.pix") + tlv("01", chave);

        String payload = tlv("00", "01")
                + tlv("26", contaRecebedor)
                + tlv("52", "0000")
                + tlv("53", "986")
                + tlv("54", valor.setScale(2, RoundingMode.HALF_UP).toPlainString())
                + tlv("58", "BR")
                + tlv("59", limitar(recebedorNome, 25))
                + tlv("60", limitar(recebedorCidade, 15))
                + tlv("62", tlv("05", txid))
                + "6304";

        return payload + crc16(payload);
    }

    static String tlv(String id, String value) {
        return id + "%02d".formatted(value.length()) + value;
    }

    private static String limitar(String texto, int max) {
        return texto.length() <= max ? texto : texto.substring(0, max);
    }

    /** CRC16-CCITT-FALSE (poly 0x1021, init 0xFFFF), 4 caracteres hexadecimais maiúsculos. */
    static String crc16(String payload) {
        int crc = 0xFFFF;
        for (byte b : payload.getBytes(StandardCharsets.UTF_8)) {
            crc ^= (b & 0xFF) << 8;
            for (int i = 0; i < 8; i++) {
                crc = (crc & 0x8000) != 0 ? (crc << 1) ^ 0x1021 : crc << 1;
                crc &= 0xFFFF;
            }
        }
        return "%04X".formatted(crc);
    }
}
