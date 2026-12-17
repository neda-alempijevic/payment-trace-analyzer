package com.paytrace.config;

import com.paytrace.detect.DetectorThresholds;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class AnalyzerPropertiesBindingTest {

    @Autowired
    private AnalyzerProperties properties;

    @Test
    void bindsDurationsFromApplicationYml() {
        assertEquals(Duration.ofMillis(3_000), properties.getAtmTimeout());
        assertEquals(Duration.ofMillis(1_500), properties.getSlowHop());
        assertEquals(Duration.ofSeconds(60), properties.getDuplicateWindow());
        assertEquals(Duration.ofMillis(10_000), properties.getReversalConfirm());
        assertEquals(Map.of(), properties.getClockOffsets());
        assertEquals(DetectorThresholds.defaults(), properties.toThresholds());
    }
}
