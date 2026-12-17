package com.paytrace.ingest;

import java.util.regex.Pattern;

/**
 * A full card number is 13 to 19 digits, written consecutively or in groups
 * separated by a space or a dash. Masked values keep at most the first 6 and
 * last 4 digits, so they never match.
 */
final class FullPan {

    private static final Pattern PAN = Pattern.compile("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");

    private FullPan() {
    }

    static void rejectIfPresent(String text) {
        if (text != null && PAN.matcher(text).find()) {
            throw new IllegalArgumentException("full PAN is not allowed");
        }
    }

    static void rejectUnmaskedField(String pan) {
        if (pan == null || pan.isBlank()) {
            return;
        }
        int digits = 0;
        int run = 0;
        for (int i = 0; i < pan.length(); i++) {
            char c = pan.charAt(i);
            if (c >= '0' && c <= '9') {
                digits++;
                run++;
                if (run > 6 || digits > 10) {
                    throw new IllegalArgumentException("full PAN is not allowed");
                }
            } else {
                run = 0;
            }
        }
    }
}
