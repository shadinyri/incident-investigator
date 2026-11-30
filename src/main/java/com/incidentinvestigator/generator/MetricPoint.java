package com.incidentinvestigator.generator;

import java.time.Instant;

public record MetricPoint(String name, Instant timestamp, double value) {
}
