package com.paytrace.domain;

/**
 * Identity of one cardholder transaction as it crosses the payment chain.
 * <p>
 * A STAN alone is not unique. It is only six digits, so the counter wraps, and
 * each terminal assigns its own sequence. The same STAN can be in flight on
 * another terminal, or reused later on this one. The terminal id and the
 * transmission date-time ({@code MMDDhhmmss}) keep those transactions apart.
 */
public record CorrelationKey(String terminalId, String stan, String transmissionDateTime) {

    public CorrelationKey {
        if (terminalId == null || terminalId.isBlank()) {
            throw new IllegalArgumentException("terminalId must not be blank");
        }
        if (!isDigits(stan, 6)) {
            throw new IllegalArgumentException("stan must be exactly 6 digits");
        }
        if (!isDigits(transmissionDateTime, 10)) {
            throw new IllegalArgumentException("transmissionDateTime must be exactly 10 digits (MMDDhhmmss)");
        }
    }

    @Override
    public String toString() {
        return terminalId + "-" + stan + "-" + transmissionDateTime;
    }

    public static CorrelationKey parse(String text) {
        if (text == null) {
            throw new IllegalArgumentException("correlation key must not be null");
        }
        int dateSep = text.lastIndexOf('-');
        int stanSep = dateSep < 0 ? -1 : text.lastIndexOf('-', dateSep - 1);
        if (stanSep <= 0 || dateSep <= stanSep) {
            throw new IllegalArgumentException(
                    "correlation key must look like terminalId-stan-MMDDhhmmss");
        }
        return new CorrelationKey(
                text.substring(0, stanSep),
                text.substring(stanSep + 1, dateSep),
                text.substring(dateSep + 1));
    }

    private static boolean isDigits(String value, int length) {
        if (value == null || value.length() != length) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }
}
