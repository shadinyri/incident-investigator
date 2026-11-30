package com.incidentinvestigator.detector;

import java.time.Instant;

public record Anomaly(String metricName, Instant timestamp, double value, double zScore) {
}
