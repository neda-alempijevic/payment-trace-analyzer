package com.paytrace.detect;

import com.paytrace.domain.Component;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionTrace;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RetransmissionDetectorTest {

    private final RetransmissionDetector detector = new RetransmissionDetector();

    @Test
    void sameComponentSeeing0200TwiceIsARetransmission() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.send(50, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.RETRANSMISSION, finding.code());
        assertEquals(Severity.INFO, finding.severity());
        assertEquals(Component.SWITCH, finding.component());
        assertEquals("Transaction " + trace.key() + " was retransmitted: the switch logged the 0200 2 times "
                + "for the same STAN.", finding.message());
        assertEquals(2, finding.evidence().size());
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void oneReceiveAndOneSendIsANormalHop() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.send(5, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }

    @Test
    void repeatsOnSeveralComponentsAreOneFinding() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.send(50, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.recv(20, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(25, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(70, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(75, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(90, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(140, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.RETRANSMISSION, finding.code());
        assertEquals(Severity.INFO, finding.severity());
        assertEquals(null, finding.component());
        assertEquals("Transaction " + trace.key() + " was retransmitted: the switch, the payment host and "
                + "the issuer each logged the 0200 2 times for the same STAN.", finding.message());
        assertEquals(6, finding.evidence().size());
        TraceFixture.assertEvidence(finding);
    }
}
