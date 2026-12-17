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

class MissingHopDetectorTest {

    private final MissingHopDetector detector = new MissingHopDetector();

    @Test
    void requestThatNeverArrivesIsLost() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(25, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.LOST_BETWEEN_HOPS, finding.code());
        assertEquals(Severity.ERROR, finding.severity());
        assertEquals(Component.SWITCH, finding.component());
        assertEquals("Transaction " + trace.key() + " failed: the switch sent the 0200 to the payment host at "
                + "2026-12-18T08:00:00.025Z, but the payment host never logged receiving it. "
                + "Check the SWITCH->PAYMENT_HOST link.", finding.message());
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void deliveredRequestIsNotALostHop() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.recv(20, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(25, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(45, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(80, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }

    @Test
    void receiveWithoutSendOrResponse() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.recv(0, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        TransactionTrace trace = fixture.trace();

        List<Finding> findings = detector.detect(trace, TraceFixture.context(trace));

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(FindingCode.NO_RESPONSE_FROM_COMPONENT, finding.code());
        assertEquals(Severity.ERROR, finding.severity());
        assertEquals(Component.PAYMENT_HOST, finding.component());
        assertEquals("Transaction " + trace.key() + " failed: the payment host received the 0200 at "
                + "2026-12-18T08:00:00Z but never sent it onward or back.", finding.message());
        TraceFixture.assertEvidence(finding);
    }

    @Test
    void switchTechnicalDeclineDoesNotFlagTheIssuer() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recv(20, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.sendResponse(40, Component.SWITCH, Mti.FINANCIAL_RESPONSE, "91", Component.ATM_GATEWAY);
        fixture.recvResponse(60, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, "91", Component.SWITCH);
        TransactionTrace trace = fixture.trace();

        assertEquals(List.of(), detector.detect(trace, TraceFixture.context(trace)));
    }
}
