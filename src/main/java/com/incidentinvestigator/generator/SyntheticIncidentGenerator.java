package com.incidentinvestigator.generator;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class SyntheticIncidentGenerator implements IncidentGenerator {

    private final Random random;

    public SyntheticIncidentGenerator(long seed) {
        this.random = new Random(seed);
    }

    public IncidentScenario generate(ScenarioType type) {
        return switch (type) {
            case LATENCY_SPIKE -> generateLatencySpike();
            case MEMORY_LEAK -> generateMemoryLeak();
            case DB_POOL_EXHAUSTION -> generateDbPoolExhaustion();
            case HEALTHY -> generateHealthy();
        };
    }

    private IncidentScenario generateLatencySpike() {
        String name = "Sudden Latency Spike in Checkout Service";
        String groundTruth = "Upstream Auth Service timeout causing retries and increased latency.";
        List<MetricPoint> metrics = new ArrayList<>();
        List<LogEntry> logs = new ArrayList<>();
        List<DeploymentEvent> deployments = new ArrayList<>();
        Instant start = Instant.parse("2026-11-30T10:00:00Z");

        deployments.add(new DeploymentEvent(
                start.minus(Duration.ofHours(2)),
                "auth-service",
                "v1.2.3",
                "Upgraded auth service token validation timeout settings"
        ));

        // 100 points, spike at 70
        for (int i = 0; i < 100; i++) {
            Instant ts = start.plus(Duration.ofMinutes(i));
            double value = 50 + random.nextDouble() * 10; // baseline 50-60ms
            if (i >= 70 && i < 85) {
                value += 400 + random.nextDouble() * 100; // spike to 450-550ms
                if (i == 70) {
                    logs.add(new LogEntry(ts, "ERROR", "Timeout calling upstream /auth/verify", "checkout-service"));
                }
            }
            metrics.add(new MetricPoint("latency", ts, value));
        }

        return new IncidentScenario(ScenarioType.LATENCY_SPIKE, name, groundTruth, metrics, logs, deployments);
    }

    private IncidentScenario generateMemoryLeak() {
        String name = "Slow Memory Leak in Search Indexer";
        String groundTruth = "Unclosed FileHandle in SearchIndexer leads to gradual heap exhaustion.";
        List<MetricPoint> metrics = new ArrayList<>();
        List<LogEntry> logs = new ArrayList<>();
        List<DeploymentEvent> deployments = new ArrayList<>();
        Instant start = Instant.parse("2026-11-30T10:00:00Z");

        deployments.add(new DeploymentEvent(
                start.minus(Duration.ofHours(5)),
                "search-indexer",
                "v2.0.1",
                "Integrated new incremental indexing parser"
        ));

        // 100 points, gradual increase
        for (int i = 0; i < 100; i++) {
            Instant ts = start.plus(Duration.ofMinutes(i));
            double value = 200 + (i * 5) + random.nextDouble() * 20; // increasing memory usage
            metrics.add(new MetricPoint("memory_usage_mb", ts, value));
            if (i == 90) {
                logs.add(new LogEntry(ts, "WARN", "High GC overhead detected (95%)", "search-indexer"));
            }
        }

        return new IncidentScenario(ScenarioType.MEMORY_LEAK, name, groundTruth, metrics, logs, deployments);
    }

    private IncidentScenario generateDbPoolExhaustion() {
        String name = "Database Connection Pool Exhaustion";
        String groundTruth = "Sudden traffic surge exceeding max pool size (50).";
        List<MetricPoint> metrics = new ArrayList<>();
        List<LogEntry> logs = new ArrayList<>();
        List<DeploymentEvent> deployments = new ArrayList<>();
        Instant start = Instant.parse("2026-11-30T10:00:00Z");

        deployments.add(new DeploymentEvent(
                start.minus(Duration.ofDays(1)),
                "order-service",
                "v1.5.0",
                "Scheduled weekly deployment"
        ));

        // 100 points, rapid increase then plateau
        for (int i = 0; i < 100; i++) {
            Instant ts = start.plus(Duration.ofMinutes(i));
            double value;
            if (i < 40) {
                value = 5 + random.nextDouble() * 5; // normal 5-10 connections
            } else if (i < 50) {
                value = 10 + (i - 40) * 4; // rapid increase
            } else {
                value = 50; // plateau at max
                if (i == 51) {
                    logs.add(new LogEntry(ts, "ERROR", "Could not get JDBC connection; pool exhausted", "order-service"));
                }
            }
            metrics.add(new MetricPoint("db_connections", ts, value));
        }

        return new IncidentScenario(ScenarioType.DB_POOL_EXHAUSTION, name, groundTruth, metrics, logs, deployments);
    }

    private IncidentScenario generateHealthy() {
        String name = "Normal Routine Operations in API Gateway";
        String groundTruth = "No incident; system operating normally with standard baseline noise.";
        List<MetricPoint> metrics = new ArrayList<>();
        List<LogEntry> logs = new ArrayList<>();
        List<DeploymentEvent> deployments = new ArrayList<>();
        Instant start = Instant.parse("2026-11-30T10:00:00Z");

        deployments.add(new DeploymentEvent(
                start.minus(Duration.ofHours(3)),
                "api-gateway",
                "v1.0.0",
                "Routine dependency update and configuration refresh"
        ));

        // 100 points of stable metric noise (baseline 50-60ms, no spikes)
        for (int i = 0; i < 100; i++) {
            Instant ts = start.plus(Duration.ofMinutes(i));
            double value = 50 + random.nextDouble() * 10; // stable noise 50-60ms
            metrics.add(new MetricPoint("latency", ts, value));
            if (i % 25 == 0) {
                logs.add(new LogEntry(ts, "INFO", "Request processed successfully", "api-gateway"));
            }
        }

        return new IncidentScenario(ScenarioType.HEALTHY, name, groundTruth, metrics, logs, deployments);
    }
}
