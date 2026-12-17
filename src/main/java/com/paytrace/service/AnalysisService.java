package com.paytrace.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paytrace.api.dto.AnalysisCreatedResponse;
import com.paytrace.api.dto.AnalysisRunResponse;
import com.paytrace.api.dto.TransactionDetailResponse;
import com.paytrace.api.dto.TransactionDetailsDocument;
import com.paytrace.api.dto.TransactionSummaryResponse;
import com.paytrace.config.AnalyzerProperties;
import com.paytrace.correlate.TraceCorrelator;
import com.paytrace.diagnose.DiagnosisEngine;
import com.paytrace.domain.LogEvent;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;
import com.paytrace.domain.TransactionDiagnosis;
import com.paytrace.domain.TransactionTrace;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.ParseResult;
import com.paytrace.persistence.AnalysisRunEntity;
import com.paytrace.persistence.AnalysisRunRepository;
import com.paytrace.persistence.AnalysisSource;
import com.paytrace.persistence.TransactionResultEntity;
import com.paytrace.persistence.TransactionResultRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class AnalysisService {

    private final LogIngestionService ingestion;
    private final TraceCorrelator correlator;
    private final DiagnosisEngine engine;
    private final AnalyzerProperties properties;
    private final SimulationService simulations;
    private final AnalysisRunRepository runs;
    private final TransactionResultRepository results;
    private final ObjectMapper objectMapper;

    public AnalysisService(LogIngestionService ingestion, TraceCorrelator correlator, DiagnosisEngine engine,
                           AnalyzerProperties properties, SimulationService simulations,
                           AnalysisRunRepository runs, TransactionResultRepository results,
                           ObjectMapper objectMapper) {
        this.ingestion = ingestion;
        this.correlator = correlator;
        this.engine = engine;
        this.properties = properties;
        this.simulations = simulations;
        this.runs = runs;
        this.results = results;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AnalysisCreatedResponse analyzeUpload(List<LogFile> files) {
        return analyze(AnalysisSource.UPLOAD, null, files);
    }

    @Transactional
    public AnalysisCreatedResponse analyzeSimulation(UUID simulationId) {
        StoredSimulation stored = simulations.get(simulationId);
        return analyze(AnalysisSource.SIMULATION, stored.seed(), read(stored));
    }

    @Transactional(readOnly = true)
    public AnalysisRunResponse getRun(UUID id, Outcome outcome, Severity severity) {
        AnalysisRunEntity run = runs.findById(id)
                .orElseThrow(() -> new UnknownResourceException("Unknown analysis run: " + id));
        List<TransactionSummaryResponse> transactions = new ArrayList<>();
        for (TransactionResultEntity row : run.getResults()) {
            if (outcome != null && row.getOutcome() != outcome) {
                continue;
            }
            if (severity != null && row.getSeverity() != severity) {
                continue;
            }
            transactions.add(new TransactionSummaryResponse(
                    row.getCorrelationKey(),
                    row.getOutcome(),
                    row.getRootCause(),
                    row.getSeverity(),
                    row.getDiagnosis()));
        }
        return new AnalysisRunResponse(
                run.getId(),
                run.getCreatedAt(),
                run.getSource(),
                run.getSeed(),
                run.getLinesParsed(),
                run.getLinesRejected(),
                run.getTotalTransactions(),
                run.getFailedTransactions(),
                List.copyOf(transactions));
    }

    @Transactional(readOnly = true)
    public TransactionDetailResponse getTransaction(UUID runId, String key) {
        if (!runs.existsById(runId)) {
            throw new UnknownResourceException("Unknown analysis run: " + runId);
        }
        TransactionResultEntity row = results.findByRun_IdAndCorrelationKey(runId, key)
                .orElseThrow(() -> new UnknownResourceException("Unknown transaction: " + key));
        TransactionDetailsDocument details = readDetails(row.getDetailsJson());
        return new TransactionDetailResponse(
                row.getCorrelationKey(),
                row.getOutcome(),
                row.getRootCause(),
                row.getSeverity(),
                row.getDiagnosis(),
                row.getTotalLatencyMs(),
                row.getTerminalId(),
                row.getStan(),
                row.getRrn(),
                details.timeline(),
                details.hopLatencies(),
                details.findings());
    }

    private AnalysisCreatedResponse analyze(AnalysisSource source, Long seed, List<LogFile> files) {
        List<LogEvent> events = new ArrayList<>();
        int rejected = 0;
        for (LogFile file : files) {
            ParseResult parsed = ingestion.ingest(file.fileName(), file.lines());
            events.addAll(parsed.events());
            rejected += parsed.errors().size();
        }
        List<TransactionTrace> traces = correlator.correlate(events, properties.getClockOffsets());
        List<TransactionDiagnosis> diagnoses = engine.diagnose(traces);
        if (diagnoses.size() != traces.size()) {
            throw new IllegalStateException("diagnosis count does not match traces");
        }

        int failed = 0;
        for (TransactionDiagnosis diagnosis : diagnoses) {
            if (diagnosis.outcome() == Outcome.FAILED || diagnosis.outcome() == Outcome.INCONSISTENT) {
                failed++;
            }
        }
        AnalysisRunEntity run = new AnalysisRunEntity(
                UUID.randomUUID(),
                Instant.now(),
                source,
                seed,
                events.size(),
                rejected,
                diagnoses.size(),
                failed);
        for (int i = 0; i < traces.size(); i++) {
            run.addResult(toResult(traces.get(i), diagnoses.get(i)));
        }
        runs.saveAndFlush(run);
        return new AnalysisCreatedResponse(
                run.getId(),
                run.getLinesParsed(),
                run.getLinesRejected(),
                run.getTotalTransactions(),
                run.getFailedTransactions());
    }

    private TransactionResultEntity toResult(TransactionTrace trace, TransactionDiagnosis diagnosis) {
        String summary = diagnosis.summary();
        if (summary.length() > 1000) {
            throw new IllegalStateException("diagnosis exceeds 1000 characters");
        }
        Severity severity = diagnosis.rootFinding() == null ? Severity.INFO : diagnosis.rootFinding().severity();
        String rrn = null;
        for (LogEvent event : trace.events()) {
            if (event.rrn() != null) {
                rrn = event.rrn();
                break;
            }
        }
        String json = writeDetails(TraceDetailsMapper.document(trace, diagnosis, correlator));
        return new TransactionResultEntity(
                trace.key().toString(),
                trace.key().terminalId(),
                trace.key().stan(),
                rrn,
                diagnosis.outcome(),
                diagnosis.rootCause(),
                severity,
                summary,
                trace.totalDuration().toMillis(),
                json);
    }

    private String writeDetails(TransactionDetailsDocument details) {
        try {
            return objectMapper.writeValueAsString(details);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not store transaction details", ex);
        }
    }

    private TransactionDetailsDocument readDetails(String json) {
        try {
            return objectMapper.readValue(json, TransactionDetailsDocument.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Could not read transaction details", ex);
        }
    }

    private static List<LogFile> read(StoredSimulation stored) {
        try {
            List<LogFile> files = new ArrayList<>();
            for (String name : stored.fileNames()) {
                files.add(new LogFile(name, Files.readAllLines(stored.directory().resolve(name), StandardCharsets.UTF_8)));
            }
            return files;
        } catch (IOException ex) {
            throw new IllegalStateException("Could not read the simulated logs", ex);
        }
    }
}
