package com.paytrace.detect;

import com.paytrace.domain.Component;
import com.paytrace.domain.Direction;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Mti;
import com.paytrace.domain.TransactionTrace;

/**
 * Shared view of the route {@code ATM_GATEWAY -> SWITCH -> PAYMENT_HOST -> ISSUER_BANK}.
 */
final class RouteChecks {

    private RouteChecks() {
    }

    /**
     * First {@code SEND} of {@code mti} whose destination never logged a matching
     * {@code RECV}. The destination is {@code to=} / {@code from=} when the line
     * names one, otherwise the next hop on the route.
     */
    static LogEvent firstDroppedSend(TransactionTrace trace, Mti mti) {
        boolean switchTechnical = mti == Mti.FINANCIAL_REQUEST && switchAnsweredTechnical(trace);
        for (LogEvent send : trace.events()) {
            if (send.direction() != Direction.SEND || send.mti() != mti) {
                continue;
            }
            Component destination = destination(send);
            if (destination == null) {
                continue;
            }
            if (switchTechnical && destination == Component.ISSUER_BANK) {
                continue;
            }
            if (!trace.has(destination, Direction.RECV, mti)) {
                return send;
            }
        }
        return null;
    }

    static Component destination(LogEvent send) {
        if (send.peer() != null) {
            return send.peer();
        }
        return send.component().next().orElse(null);
    }

    /** The switch answered the ATM itself with {@code rc=91} or {@code rc=96}. */
    static boolean switchAnsweredTechnical(TransactionTrace trace) {
        for (LogEvent event : trace.events()) {
            if (event.component() == Component.SWITCH
                    && event.direction() == Direction.SEND
                    && event.mti() == Mti.FINANCIAL_RESPONSE
                    && isTechnical(event.responseCode())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTechnical(String responseCode) {
        return "91".equals(responseCode) || "96".equals(responseCode);
    }
}
