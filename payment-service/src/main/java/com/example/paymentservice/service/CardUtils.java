package com.example.paymentservice.service;

import java.time.YearMonth;

/** Utilitários de cartão: detecção de bandeira, Luhn e validade. Nenhum dado é logado ou persistido aqui. */
final class CardUtils {

    private CardUtils() {
    }

    static String detectarBandeira(String n) {
        if (n.startsWith("4011") || n.startsWith("4312") || n.startsWith("4389") || n.startsWith("4514")
                || n.startsWith("4576") || n.startsWith("5041") || n.startsWith("5066") || n.startsWith("5067")
                || n.startsWith("509") || n.startsWith("6277") || n.startsWith("6362") || n.startsWith("6363")
                || n.startsWith("650") || n.startsWith("6516") || n.startsWith("6550")) {
            return "Elo";
        }
        if (n.startsWith("606282") || n.startsWith("3841")) return "Hipercard";
        if (n.startsWith("4")) return "Visa";
        if (n.matches("^(5[1-5]).*") || n.matches("^(222[1-9]|22[3-9]\\d|2[3-6]\\d{2}|27[01]\\d|2720).*")) {
            return "Mastercard";
        }
        if (n.startsWith("34") || n.startsWith("37")) return "American Express";
        if (n.matches("^(30[0-5]|36|38|39).*")) return "Diners Club";
        if (n.startsWith("6011") || n.startsWith("65")) return "Discover";
        if (n.startsWith("35")) return "JCB";
        return "Desconhecida";
    }

    /** Algoritmo de Luhn. */
    static boolean luhnValido(String numero) {
        int soma = 0;
        boolean dobrar = false;
        for (int i = numero.length() - 1; i >= 0; i--) {
            int d = numero.charAt(i) - '0';
            if (dobrar) {
                d *= 2;
                if (d > 9) d -= 9;
            }
            soma += d;
            dobrar = !dobrar;
        }
        return soma % 10 == 0;
    }

    /** validade no formato MM/YY; vale até o último dia do mês indicado. */
    static boolean expirado(String validade) {
        int mes = Integer.parseInt(validade.substring(0, 2));
        int ano = 2000 + Integer.parseInt(validade.substring(3, 5));
        return YearMonth.of(ano, mes).isBefore(YearMonth.now());
    }
}
