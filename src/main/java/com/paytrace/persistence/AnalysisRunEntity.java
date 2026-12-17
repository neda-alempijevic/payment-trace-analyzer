package com.paytrace.persistence;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "analysis_run")
public class AnalysisRunEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private AnalysisSource source;

    @Column(name = "seed")
    private Long seed;

    @Column(name = "lines_parsed", nullable = false)
    private int linesParsed;

    @Column(name = "lines_rejected", nullable = false)
    private int linesRejected;

    @Column(name = "total_transactions", nullable = false)
    private int totalTransactions;

    @Column(name = "failed_transactions", nullable = false)
    private int failedTransactions;

    @OneToMany(mappedBy = "run", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<TransactionResultEntity> results = new ArrayList<>();

    protected AnalysisRunEntity() {
    }

    public AnalysisRunEntity(UUID id, Instant createdAt, AnalysisSource source, Long seed,
                             int linesParsed, int linesRejected, int totalTransactions, int failedTransactions) {
        this.id = Objects.requireNonNull(id, "id");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.source = Objects.requireNonNull(source, "source");
        this.seed = seed;
        if (linesParsed < 0 || linesRejected < 0 || totalTransactions < 0 || failedTransactions < 0) {
            throw new IllegalArgumentException("counts must be >= 0");
        }
        if (failedTransactions > totalTransactions) {
            throw new IllegalArgumentException("failedTransactions cannot exceed totalTransactions");
        }
        this.linesParsed = linesParsed;
        this.linesRejected = linesRejected;
        this.totalTransactions = totalTransactions;
        this.failedTransactions = failedTransactions;
    }

    public void addResult(TransactionResultEntity result) {
        Objects.requireNonNull(result, "result");
        results.add(result);
        result.setRun(this);
    }

    public UUID getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public AnalysisSource getSource() {
        return source;
    }

    public Long getSeed() {
        return seed;
    }

    public int getLinesParsed() {
        return linesParsed;
    }

    public int getLinesRejected() {
        return linesRejected;
    }

    public int getTotalTransactions() {
        return totalTransactions;
    }

    public int getFailedTransactions() {
        return failedTransactions;
    }

    public List<TransactionResultEntity> getResults() {
        return results;
    }
}
