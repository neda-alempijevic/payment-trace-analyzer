package com.paytrace.api;

import java.util.regex.Pattern;

/**
 * Looks for a full card number in an API response. Run ids, simulation ids,
 * and correlation keys are removed first: a UUID or a STAN-plus-time key can
 * contain a 13-to-19 digit run that is not a PAN.
 */
final class ResponsePanScan {

    private static final Pattern UUID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    /** Stan plus transmission time is 6 digits, a dash, and 10 digits. */
    private static final Pattern CORRELATION_KEY = Pattern.compile("ATM\\d{5}-\\d{6}-\\d{10}");
    private static final Pattern FULL_PAN = Pattern.compile("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");

    private ResponsePanScan() {
    }

    static boolean containsFullPan(String body) {
        if (body == null || body.isEmpty()) {
            return false;
        }
        String scanned = UUID.matcher(body).replaceAll("ID");
        scanned = CORRELATION_KEY.matcher(scanned).replaceAll("KEY");
        return FULL_PAN.matcher(scanned).find();
    }
}
