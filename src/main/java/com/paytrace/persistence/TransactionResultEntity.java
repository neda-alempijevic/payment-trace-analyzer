package com.paytrace.persistence;

import com.paytrace.domain.FindingCode;
import com.paytrace.domain.Outcome;
import com.paytrace.domain.Severity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.Objects;

@Entity
@Table(
        name = "transaction_result",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_transaction_result_run_key",
                columnNames = {"run_id", "correlation_key"}),
        indexes = @Index(name = "idx_transaction_result_run_id", columnList = "run_id"))
public class TransactionResultEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id", nullable = false)
    private AnalysisRunEntity run;

    @Column(name = "correlation_key", nullable = false)
    private String correlationKey;

    @Column(name = "terminal_id", nullable = false)
    private String terminalId;

    @Column(name = "stan", nullable = false, length = 6)
    private String stan;

    @Column(name = "rrn")
    private String rrn;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20)
    private Outcome outcome;

    @Enumerated(EnumType.STRING)
    @Column(name = "root_cause", nullable = false, length = 40)
    private FindingCode rootCause;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private Severity severity;

    @Column(name = "diagnosis", nullable = false, length = 1000)
    private String diagnosis;

    @Column(name = "total_latency_ms", nullable = false)
    private long totalLatencyMs;

    @JdbcTypeCode(SqlTypes.CLOB)
    @Column(name = "details_json", nullable = false)
    private String detailsJson;

    protected TransactionResultEntity() {
    }

    public TransactionResultEntity(String correlationKey, String terminalId, String stan, String rrn,
                                   Outcome outcome, FindingCode rootCause, Severity severity, String diagnosis,
                                   long totalLatencyMs, String detailsJson) {
        if (correlationKey == null || correlationKey.isBlank()) {
            throw new IllegalArgumentException("correlationKey must not be blank");
        }
        if (terminalId == null || terminalId.isBlank()) {
            throw new IllegalArgumentException("terminalId must not be blank");
        }
        if (stan == null || stan.isBlank()) {
            throw new IllegalArgumentException("stan must not be blank");
        }
        this.correlationKey = correlationKey;
        this.terminalId = terminalId;
        this.stan = stan;
        this.rrn = rrn;
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        this.rootCause = Objects.requireNonNull(rootCause, "rootCause");
        this.severity = Objects.requireNonNull(severity, "severity");
        if (diagnosis == null || diagnosis.isBlank() || diagnosis.length() > 1000) {
            throw new IllegalArgumentException("diagnosis must be 1 to 1000 characters");
        }
        if (totalLatencyMs < 0) {
            throw new IllegalArgumentException("totalLatencyMs must be >= 0");
        }
        if (detailsJson == null || detailsJson.isBlank()) {
            throw new IllegalArgumentException("detailsJson must not be blank");
        }
        this.diagnosis = diagnosis;
        this.totalLatencyMs = totalLatencyMs;
        this.detailsJson = detailsJson;
    }

    void setRun(AnalysisRunEntity run) {
        this.run = run;
    }

    public Long getId() {
        return id;
    }

    public AnalysisRunEntity getRun() {
        return run;
    }

    public String getCorrelationKey() {
        return correlationKey;
    }

    public String getTerminalId() {
        return terminalId;
    }

    public String getStan() {
        return stan;
    }

    public String getRrn() {
        return rrn;
    }

    public Outcome getOutcome() {
        return outcome;
    }

    public FindingCode getRootCause() {
        return rootCause;
    }

    public Severity getSeverity() {
        return severity;
    }

    public String getDiagnosis() {
        return diagnosis;
    }

    public long getTotalLatencyMs() {
        return totalLatencyMs;
    }

    public String getDetailsJson() {
        return detailsJson;
    }
}
