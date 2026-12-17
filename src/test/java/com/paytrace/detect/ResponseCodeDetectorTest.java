package com.paytrace.detect;

import com.paytrace.domain.Component;
import com.paytrace.domain.Finding;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Mti;
import com.paytrace.domain.ResponseCode;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionTrace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResponseCodeDetectorTest {

    private final ResponseCodeDetector detector = new ResponseCodeDetector();

    @ParameterizedTest
    @ValueSource(strings = {"05", "14", "51", "61"})
    void businessDeclineNamesTheCode(String rc) {
        List<Finding> findings = detect(rc);

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.BUSINESS_DECLINE, finding.code());
        assertEquals(Severity.INFO, finding.severity());
        assertTrue(finding.message().contains(rc));
        assertTrue(finding.message().contains(ResponseCode.fromCode(rc).orElseThrow().description()));
        TraceFixture.assertEvidence(finding);
    }

    @ParameterizedTest
    @ValueSource(strings = {"91", "96"})
    void technicalDeclineNamesTheCode(String rc) {
        List<Finding> findings = detect(rc);

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.TECHNICAL_DECLINE, finding.code());
        assertEquals(Severity.ERROR, finding.severity());
        assertTrue(finding.message().contains(rc));
        assertTrue(finding.message().contains(ResponseCode.fromCode(rc).orElseThrow().description()));
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void approvedResponseIsNotADecline() {
        assertEquals(List.of(), detect("00"));
    }

    @Test
    void duplicateTransmissionIsNotOneOfTheseRules() {
        assertEquals(List.of(), detect("94"));
    }

    private List<Finding> detect(String rc) {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recvResponse(100, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, rc, Component.SWITCH);
        TransactionTrace trace = fixture.trace();
        return detector.detect(trace, TraceFixture.context(trace));
    }
}
