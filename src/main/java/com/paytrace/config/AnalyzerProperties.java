package com.paytrace.config;

import com.paytrace.detect.DetectorThresholds;
import com.paytrace.domain.Component;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Bound from {@code analyzer.*}. Durations use a suffix such as {@code 3000ms}
 * or {@code 60s}. Clock offsets are subtracted before events are ordered;
 * an empty map leaves every timestamp as logged.
 */
@ConfigurationProperties(prefix = "analyzer")
public class AnalyzerProperties {

    private Duration atmTimeout;
    private Duration slowHop;
    private Duration duplicateWindow;
    private Duration reversalConfirm;
    private Map<Component, Duration> clockOffsets = new LinkedHashMap<>();

    public Duration getAtmTimeout() {
        return atmTimeout;
    }

    public void setAtmTimeout(Duration atmTimeout) {
        this.atmTimeout = atmTimeout;
    }

    public Duration getSlowHop() {
        return slowHop;
    }

    public void setSlowHop(Duration slowHop) {
        this.slowHop = slowHop;
    }

    public Duration getDuplicateWindow() {
        return duplicateWindow;
    }

    public void setDuplicateWindow(Duration duplicateWindow) {
        this.duplicateWindow = duplicateWindow;
    }

    public Duration getReversalConfirm() {
        return reversalConfirm;
    }

    public void setReversalConfirm(Duration reversalConfirm) {
        this.reversalConfirm = reversalConfirm;
    }

    public Map<Component, Duration> getClockOffsets() {
        return Map.copyOf(clockOffsets);
    }

    public void setClockOffsets(Map<Component, Duration> clockOffsets) {
        Map<Component, Duration> copy = new LinkedHashMap<>();
        if (clockOffsets != null) {
            for (Map.Entry<Component, Duration> entry : clockOffsets.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    throw new IllegalArgumentException("clockOffsets must not contain null");
                }
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        this.clockOffsets = copy;
    }

    public DetectorThresholds toThresholds() {
        return new DetectorThresholds(atmTimeout, slowHop, duplicateWindow, reversalConfirm);
    }
}
