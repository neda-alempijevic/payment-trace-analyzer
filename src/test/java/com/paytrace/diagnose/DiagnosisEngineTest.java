package com.paytrace.diagnose;

import com.paytrace.detect.TraceFixture;
import com.paytrace.domain.Component;
import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Mti;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiagnosisEngineTest {

    private final DiagnosisEngine engine = new DiagnosisEngine();

    @Test
    void raceBeatsTimeout() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recv(10, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.recv(1_000, Component.SWITCH, Mti.REVERSAL_REQUEST, null);
        fixture.sendResponse(1_100, Component.SWITCH, Mti.REVERSAL_RESPONSE, "00", Component.ATM_GATEWAY);
        fixture.send(1_500, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.recv(1_520, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(1_530, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(1_550, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(1_600, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.timeout(3_000, 3_000);
        TransactionTrace trace = fixture.trace();

        TransactionDiagnosis diagnosis = engine.diagnose(List.of(trace)).get(0);

        assertEquals(FindingCode.PROCESSED_AFTER_REVERSAL, diagnosis.rootCause());
        assertEquals(Outcome.INCONSISTENT, diagnosis.outcome());
        assertEquals("Transaction " + trace.key() + " is inconsistent: a retransmitted 0200 with the same STAN "
                + "reached the switch 500 ms after the reversal and was approved. Funds may be held without "
                + "cash dispensed; manual check required.", diagnosis.summary());
        assertEquals(List.of(FindingCode.TIMEOUT),
                diagnosis.supportingFindings().stream().map(finding -> finding.code()).toList());
        assertEquals("Transaction " + trace.key() + ": the ATM timed out after 3,000 ms and no 0210 arrived.",
                diagnosis.supportingFindings().get(0).message());
        assertEquals(trace.events(), diagnosis.timeline());
        assertTrue(diagnosis.summary().contains(trace.key().toString()));
    }

    @Test
    void cleanTraceIsApprovedWithNoRootCause() {
        TraceFixture fixture = TraceFixture.of("100001");
        fixture.send(0, Component.ATM_GATEWAY, Mti.FINANCIAL_REQUEST, Component.SWITCH);
        fixture.recv(20, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.ATM_GATEWAY);
        fixture.send(25, Component.SWITCH, Mti.FINANCIAL_REQUEST, Component.PAYMENT_HOST);
        fixture.recv(45, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.send(50, Component.PAYMENT_HOST, Mti.FINANCIAL_REQUEST, null);
        fixture.recv(70, Component.ISSUER_BANK, Mti.FINANCIAL_REQUEST, null);
        fixture.sendResponse(120, Component.ISSUER_BANK, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.recvResponse(140, Component.PAYMENT_HOST, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.sendResponse(145, Component.PAYMENT_HOST, Mti.FINANCIAL_RESPONSE, "00", null);
        fixture.recvResponse(165, Component.SWITCH, Mti.FINANCIAL_RESPONSE, "00", Component.PAYMENT_HOST);
        fixture.sendResponse(170, Component.SWITCH, Mti.FINANCIAL_RESPONSE, "00", Component.ATM_GATEWAY);
        fixture.recvResponse(190, Component.ATM_GATEWAY, Mti.FINANCIAL_RESPONSE, "00", Component.SWITCH);
        fixture.dispensed(220);
        TransactionTrace trace = fixture.trace();

        TransactionDiagnosis diagnosis = engine.diagnose(List.of(trace)).get(0);

        assertEquals(FindingCode.NONE, diagnosis.rootCause());
        assertEquals(Outcome.APPROVED, diagnosis.outcome());
        assertEquals(List.of(), diagnosis.supportingFindings());
        assertEquals("Transaction " + trace.key() + " was approved and cash was dispensed.", diagnosis.summary());
        assertEquals(trace.key(), diagnosis.key());
        assertEquals(trace.events(), diagnosis.timeline());
    }
}
