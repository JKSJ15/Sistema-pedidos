package com.example.paymentservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class PixServiceTest {

    private final PixService pixService = new PixService("chave@example.com", "LOJA TESTE", "SAO PAULO");

    @Test
    void crc16MatchesKnownVector() {
        assertEquals("29B1", PixService.crc16("123456789"));
    }

    @Test
    void copiaEColaHasValidStructureAndChecksum() {
        String txid = pixService.gerarTxid();
        String payload = pixService.gerarCopiaECola(txid, new BigDecimal("199.9"));

        assertEquals(32, txid.length());
        assertTrue(payload.startsWith("000201"));
        assertTrue(payload.contains("5406199.90")); // campo 54, tamanho 06, valor 199.90
        assertTrue(payload.contains(txid));
        assertTrue(payload.length() <= 500);

        String corpo = payload.substring(0, payload.length() - 4);
        assertEquals(PixService.crc16(corpo), payload.substring(payload.length() - 4));
    }
}
