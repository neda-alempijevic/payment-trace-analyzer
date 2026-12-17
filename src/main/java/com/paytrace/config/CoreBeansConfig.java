package com.paytrace.config;

import com.paytrace.correlate.TraceCorrelator;
import com.paytrace.detect.DuplicateSuspectDetector;
import com.paytrace.detect.MissingHopDetector;
import com.paytrace.detect.ResponseCodeDetector;
import com.paytrace.detect.RetransmissionDetector;
import com.paytrace.detect.ReversalDetector;
import com.paytrace.detect.ReversalRaceDetector;
import com.paytrace.detect.SlowHopDetector;
import com.paytrace.detect.TimeoutDetector;
import com.paytrace.diagnose.DiagnosisEngine;
import com.paytrace.ingest.KeyValueLineParser;
import com.paytrace.ingest.LogIngestionService;
import com.paytrace.ingest.PipeLineParser;
import com.paytrace.simulate.ScenarioGenerator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Wires the core types. The core packages themselves stay free of Spring.
 */
@Configuration
@EnableConfigurationProperties(AnalyzerProperties.class)
public class CoreBeansConfig {

    @Bean
    KeyValueLineParser keyValueLineParser() {
        return new KeyValueLineParser();
    }

    @Bean
    PipeLineParser pipeLineParser() {
        return new PipeLineParser();
    }

    @Bean
    LogIngestionService logIngestionService(KeyValueLineParser keyValueLineParser, PipeLineParser pipeLineParser) {
        return new LogIngestionService(List.of(keyValueLineParser, pipeLineParser));
    }

    @Bean
    TraceCorrelator traceCorrelator() {
        return new TraceCorrelator();
    }

    @Bean
    ReversalRaceDetector reversalRaceDetector() {
        return new ReversalRaceDetector();
    }

    @Bean
    ReversalDetector reversalDetector() {
        return new ReversalDetector();
    }

    @Bean
    MissingHopDetector missingHopDetector() {
        return new MissingHopDetector();
    }

    @Bean
    TimeoutDetector timeoutDetector() {
        return new TimeoutDetector();
    }

    @Bean
    ResponseCodeDetector responseCodeDetector() {
        return new ResponseCodeDetector();
    }

    @Bean
    DuplicateSuspectDetector duplicateSuspectDetector() {
        return new DuplicateSuspectDetector();
    }

    @Bean
    RetransmissionDetector retransmissionDetector() {
        return new RetransmissionDetector();
    }

    @Bean
    SlowHopDetector slowHopDetector() {
        return new SlowHopDetector();
    }

    @Bean
    DiagnosisEngine diagnosisEngine(
            AnalyzerProperties properties,
            ReversalRaceDetector reversalRaceDetector,
            ReversalDetector reversalDetector,
            MissingHopDetector missingHopDetector,
            TimeoutDetector timeoutDetector,
            ResponseCodeDetector responseCodeDetector,
            DuplicateSuspectDetector duplicateSuspectDetector,
            RetransmissionDetector retransmissionDetector,
            SlowHopDetector slowHopDetector) {
        return new DiagnosisEngine(properties.toThresholds(), List.of(
                reversalRaceDetector,
                reversalDetector,
                missingHopDetector,
                timeoutDetector,
                responseCodeDetector,
                duplicateSuspectDetector,
                retransmissionDetector,
                slowHopDetector));
    }

    @Bean
    ScenarioGenerator scenarioGenerator() {
        return new ScenarioGenerator();
    }
}
