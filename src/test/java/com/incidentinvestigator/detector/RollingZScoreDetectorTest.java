package com.incidentinvestigator.detector;

import com.incidentinvestigator.generator.MetricPoint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RollingZScoreDetectorTest {

    @Test
    @DisplayName("Detect a clear spike in metrics")
    void testDetectSpike() {
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 3.0);
        List<MetricPoint> metrics = new ArrayList<>();
        Instant now = Instant.now();

        // 5 baseline points with small noise
        metrics.add(new MetricPoint("latency", now.plusSeconds(0), 10.1));
        metrics.add(new MetricPoint("latency", now.plusSeconds(1), 9.9));
        metrics.add(new MetricPoint("latency", now.plusSeconds(2), 10.0));
        metrics.add(new MetricPoint("latency", now.plusSeconds(3), 10.2));
        metrics.add(new MetricPoint("latency", now.plusSeconds(4), 9.8));
        
        // 1 spike
        metrics.add(new MetricPoint("latency", now.plusSeconds(5), 100.0));

        List<Anomaly> anomalies = detector.detect(metrics);
        assertEquals(1, anomalies.size());
        assertEquals(100.0, anomalies.get(0).value());
        assertTrue(anomalies.get(0).zScore() > 3.0);
    }

    @Test
    @DisplayName("No anomalies in flat baseline")
    void testFlatBaseline() {
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 3.0);
        List<MetricPoint> metrics = new ArrayList<>();
        Instant now = Instant.now();

        for (int i = 0; i < 10; i++) {
            metrics.add(new MetricPoint("latency", now.plusSeconds(i), 10.0));
        }

        List<Anomaly> anomalies = detector.detect(metrics);
        assertTrue(anomalies.isEmpty(), "Flat data should not produce anomalies");
    }

    @Test
    @DisplayName("Handle multiple metric names independently")
    void testMultiMetric() {
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 3.0);
        List<MetricPoint> metrics = new ArrayList<>();
        Instant now = Instant.now();

        for (int i = 0; i < 10; i++) {
            metrics.add(new MetricPoint("latency", now.plusSeconds(i), 10.0 + (i % 2 == 0 ? 0.1 : -0.1)));
            metrics.add(new MetricPoint("cpu", now.plusSeconds(i), 20.0 + (i % 2 == 0 ? 0.1 : -0.1)));
        }
        // Spike in cpu only
        metrics.add(new MetricPoint("cpu", now.plusSeconds(10), 200.0));

        List<Anomaly> anomalies = detector.detect(metrics);
        assertEquals(1, anomalies.size());
        assertEquals("cpu", anomalies.get(0).metricName());
    }

    @Test
    @DisplayName("Handle small or empty lists gracefully")
    void testEmptyList() {
        RollingZScoreDetector detector = new RollingZScoreDetector(5, 3.0);
        assertTrue(detector.detect(List.of()).isEmpty());
        
        List<MetricPoint> tooSmall = List.of(new MetricPoint("m", Instant.now(), 1.0));
        assertTrue(detector.detect(tooSmall).isEmpty());
    }
}
