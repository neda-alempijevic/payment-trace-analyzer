package com.paytrace.persistence;

import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
class AnalysisPersistenceTest {

    @Autowired
    private AnalysisRunRepository runs;

    @Autowired
    private TestEntityManager em;

    @Test
    void saveAndReloadRunWithResults() {
        AnalysisRunEntity run = new AnalysisRunEntity(
                UUID.randomUUID(),
                Instant.parse("2026-12-18T12:38:50Z"),
                AnalysisSource.SIMULATION,
                42L,
                20,
                1,
                2,
                1);
        run.addResult(row(
                "ATM00417-392763-1218123850",
                "ATM00417",
                "392763",
                Outcome.APPROVED,
                FindingCode.NONE,
                Severity.INFO,
                "Transaction ATM00417-392763-1218123850 was approved and cash was dispensed.",
                430));
        run.addResult(row(
                "ATM00418-576170-1218124350",
                "ATM00418",
                "576170",
                Outcome.FAILED,
                FindingCode.LATE_RESPONSE_REVERSED,
                Severity.ERROR,
                "Transaction ATM00418-576170-1218124350 failed: the issuer approved after the wait.",
                3_600));

        UUID id = runs.saveAndFlush(run).getId();
        em.clear();

        AnalysisRunEntity loaded = runs.findById(id).orElseThrow();
        assertEquals(Instant.parse("2026-12-18T12:38:50Z"), loaded.getCreatedAt());
        assertEquals(AnalysisSource.SIMULATION, loaded.getSource());
        assertEquals(42L, loaded.getSeed());
        assertEquals(20, loaded.getLinesParsed());
        assertEquals(1, loaded.getLinesRejected());
        assertEquals(2, loaded.getTotalTransactions());
        assertEquals(1, loaded.getFailedTransactions());
        assertEquals(List.of("ATM00417-392763-1218123850", "ATM00418-576170-1218124350"),
                loaded.getResults().stream().map(TransactionResultEntity::getCorrelationKey).toList());

        TransactionResultEntity failed = loaded.getResults().get(1);
        assertEquals(Outcome.FAILED, failed.getOutcome());
        assertEquals(FindingCode.LATE_RESPONSE_REVERSED, failed.getRootCause());
        assertEquals(Severity.ERROR, failed.getSeverity());
        assertEquals("ATM00418", failed.getTerminalId());
        assertEquals("576170", failed.getStan());
        assertEquals("558932262626", failed.getRrn());
        assertEquals(3_600, failed.getTotalLatencyMs());
        assertTrue(failed.getDiagnosis().contains("ATM00418-576170-1218124350"));
        assertTrue(failed.getDetailsJson().contains("ATM_GATEWAY.log"));
        assertEquals(id, failed.getRun().getId());
    }

    @Test
    void uploadRunAllowsANullSeed() {
        AnalysisRunEntity run = new AnalysisRunEntity(
                UUID.randomUUID(),
                Instant.parse("2026-12-18T13:00:00Z"),
                AnalysisSource.UPLOAD,
                null,
                0,
                0,
                0,
                0);
        UUID id = runs.saveAndFlush(run).getId();
        em.clear();

        AnalysisRunEntity loaded = runs.findById(id).orElseThrow();
        assertEquals(AnalysisSource.UPLOAD, loaded.getSource());
        assertNull(loaded.getSeed());
        assertTrue(loaded.getResults().isEmpty());
    }

    private static TransactionResultEntity row(String key, String terminalId, String stan, Outcome outcome,
                                               FindingCode rootCause, Severity severity, String diagnosis,
                                               long latencyMs) {
        return new TransactionResultEntity(
                key,
                terminalId,
                stan,
                "558932262626",
                outcome,
                rootCause,
                severity,
                diagnosis,
                latencyMs,
                "{\"timeline\":[{\"file\":\"ATM_GATEWAY.log\",\"lineNumber\":2}],\"hopLatencies\":[],\"findings\":[]}");
    }
}
