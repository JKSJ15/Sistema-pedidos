package com.example.paymentservice.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CardUtilsTest {

    @Test
    void detectsBrands() {
        assertEquals("Visa", CardUtils.detectarBandeira("4111111111111111"));
        assertEquals("Mastercard", CardUtils.detectarBandeira("5555555555554444"));
        assertEquals("American Express", CardUtils.detectarBandeira("378282246310005"));
    }

    @Test
    void luhn() {
        assertTrue(CardUtils.luhnValido("4111111111111111"));
        assertFalse(CardUtils.luhnValido("4111111111111112"));
    }

    @Test
    void expiry() {
        assertTrue(CardUtils.expirado("01/20"));
        assertFalse(CardUtils.expirado("12/99"));
    }
}
