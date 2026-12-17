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
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReversalDetectorTest {

    private final ReversalDetector detector = new ReversalDetector();

    @Test
    void reversalWithNoResponseIsUnconfirmed() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.REVERSAL_REQUEST, null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.REVERSAL_UNCONFIRMED, finding.code());
        assertEquals(Severity.CRITICAL, finding.severity());
        assertEquals("Transaction " + trace.key() + " is inconsistent: reversal 0400 at "
                + "2026-12-18T08:00:00Z was not confirmed.", finding.message());
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void responseInsideTenSecondsIsConfirmed() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.REVERSAL_REQUEST, null);
        fixture.sendResponse(10_000, Component.ISSUER_BANK, Mti.REVERSAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }

    @Test
    void responseAfterTenSecondsIsStillUnconfirmed() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.REVERSAL_REQUEST, null);
        fixture.sendResponse(10_001, Component.ISSUER_BANK, Mti.REVERSAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        assertEquals(FindingCode.REVERSAL_UNCONFIRMED, findings.get(0).code());
        assertTrue(findings.get(0).message().contains("10,001"));
    }

    @Test
    void reversalAdviceWithout0430IsUnconfirmed() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.REVERSAL_ADVICE, null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        assertEquals(FindingCode.REVERSAL_UNCONFIRMED, findings.get(0).code());
        assertTrue(findings.get(0).message().contains("0420"));
    }

    @Test
    void lostRequestAndLostReversalAreLeftToTheHopRule() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recv(20, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.send(25, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.send(3_010, Component.ATM_GATEWAY, Mti.REVERSAL_REQUEST, Component.SWITCH);
        fixture.recv(3_030, Component.SWITCH, Mti.REVERSAL_REQUEST, Component.ATM_GATEWAY);
        fixture.send(3_035, Component.SWITCH, Mti.REVERSAL_REQUEST, Component.PAYMENT_HOST);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }
}
