package com.paytrace.correlate;

import com.paytrace.domain.Component;
import com.paytrace.domain.Mti;

import java.time.Duration;
import java.util.Objects;

/**
 * How long one component held a request before sending it onward.
 * {@code processing} runs from that component's receive of {@code requestMti}
 * to the send that continues the exchange: the same request forwarded to the
 * next hop, or the matching response when the component is the end of the chain.
 */
public record HopLatency(Component component, Mti requestMti, Duration processing) {

    public HopLatency {
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(requestMti, "requestMti");
        Objects.requireNonNull(processing, "processing");
        if (!requestMti.isRequest()) {
            throw new IllegalArgumentException("requestMti must be a request");
        }
    }
}
