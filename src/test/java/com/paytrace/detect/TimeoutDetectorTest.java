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

class TimeoutDetectorTest {

    private final TimeoutDetector detector = new TimeoutDetector();

    @Test
    void atmTimeoutWithNoApproval() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.timeout(3_000, 3_000);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.TIMEOUT, finding.code());
        assertEquals(Severity.ERROR, finding.severity());
        assertEquals(Component.ATM_GATEWAY, finding.component());
        assertEquals("Transaction " + trace.key() + " failed: the ATM timed out after 3,000 ms and no 0210 "
                + "arrived. No cash was dispensed.", finding.message());
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void lateApprovalAfterTheAtmTimeoutWasReversed() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.timeout(3_000, 3_000);
        fixture.send(3_010, Component.ATM_GATEWAY, Mti.REVERSAL_REQUEST, Component.SWITCH);
        fixture.sendResponse(3_200, Component.ISSUER_BANK, Mti.REVERSAL_RESPONSE, "00", null);
        fixture.sendResponse(3_600, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        assertEquals(FindingCode.LATE_RESPONSE_REVERSED, findings.get(0).code());
        assertEquals(Severity.ERROR, findings.get(0).severity());
        assertEquals("Transaction " + trace.key() + " failed: the issuer approved after 3,600 ms, but the ATM "
                + "timed out at 3,000 ms and sent a reversal (0400), which was confirmed (0410). The customer "
                + "was not debited; no cash was dispensed.", findings.get(0).message());
        TraceFixture.assertEvidence(findings.get(0));
    }

    @Test
    void responseAtTheAtmLimitIsNotATimeout() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recvResponse(3_000, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, "00", Component.SWITCH);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }
}
