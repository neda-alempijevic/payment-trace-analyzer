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

class DuplicateSuspectDetectorTest {

    private final DuplicateSuspectDetector detector = new DuplicateSuspectDetector();

    @Test
    void laterApprovalWithTheSameCardAmountAndTerminalIsADuplicate() {
        TraceFixture earlier = approved("100001", "1218080000", 0);
        TraceFixture later = approved("100002", "1218080030", 30_000);
        TransactionTrace first = earlier.trace();
        TransactionTrace second = later.trace();
        AnalysisContext context = TraceFixture.context(first, second);

        List<Finding> onLater = detector.detect(second, context);
        assertEquals(List.of(), detector.detect(first, context));

        assertEquals(1, onLater.size());
        Finding finding = onLater.get(0);
        assertEquals(FindingCode.SUSPECTED_DUPLICATE, finding.code());
        assertEquals(Severity.WARNING, finding.severity());
        assertTrue(finding.message().contains(second.key().toString()));
        assertTrue(finding.message().contains(first.key().toString()));
        assertTrue(finding.message().contains("990000******4242"));
        assertTrue(finding.message().contains("200,000"));
        assertTrue(finding.message().contains("30 s apart"));
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void gapPastTheWindowIsNotADuplicate() {
        TraceFixture earlier = approved("100001", "1218080000", 0);
        TraceFixture later = approved("100002", "1218080101", 60_001);
        TransactionTrace first = earlier.trace();
        TransactionTrace second = later.trace();
        AnalysisContext context = TraceFixture.context(first, second);

        assertEquals(List.of(), detector.detect(second, context));
        assertEquals(List.of(), detector.detect(first, context));
    }

    private static TraceFixture approved(String stan, String transmissionDateTime, long offsetMs) {
        TraceFixture fixture = TraceFixture.of("ATM00417", stan, transmissionDateTime)
                .card("990000******4242", 200_000L);
        fixture.send(offsetMs, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recvResponse(offsetMs + 100, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, "00", Component.SWITCH);
        return fixture;
    }
}
