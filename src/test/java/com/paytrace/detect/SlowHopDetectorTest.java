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

class SlowHopDetectorTest {

    private final SlowHopDetector detector = new SlowHopDetector();

    @Test
    void hopOver1500MillisecondsIsSlow() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(1_501, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.SLOW_COMPONENT, finding.code());
        assertEquals(Severity.WARNING, finding.severity());
        assertEquals(Component.ISSUER_BANK, finding.component());
        assertEquals("Transaction " + trace.key() + " was approved, but the issuer took 1,501 ms of the "
                + "1,501 ms total (100%).", finding.message());
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void hopAt1500MillisecondsIsNotSlow() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(1_500, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }
}
