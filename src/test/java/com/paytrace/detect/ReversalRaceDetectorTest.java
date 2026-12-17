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

class ReversalRaceDetectorTest {

    private final ReversalRaceDetector detector = new ReversalRaceDetector();

    @Test
    void requestProcessedAfterReversalIsCritical() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.REVERSAL_REQUEST, null);
        fixture.recv(500, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(600, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.PROCESSED_AFTER_REVERSAL, finding.code());
        assertEquals(Severity.CRITICAL, finding.severity());
        assertEquals(Component.ISSUER_BANK, finding.component());
        assertEquals("Transaction " + trace.key() + " is inconsistent: a retransmitted 0200 with the same STAN "
                + "reached the issuer 500 ms after the reversal and was approved. Funds may be held without "
                + "cash dispensed; manual check required.", finding.message());
        TraceFixture.assertEvidence(finding);
        assertTrue(finding.message().contains(trace.key().toString()));
    }

    @Test
    void requestBeforeTheReversalIsNotARace() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(50, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.recv(100, Component.ISSUER_BANK, Mti.REVERSAL_REQUEST, null);
        fixture.sendResponse(150, Component.ISSUER_BANK, Mti.REVERSAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }
}
