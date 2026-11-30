package com.incidentinvestigator.detector;

import com.incidentinvestigator.generator.MetricPoint;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class RollingZScoreDetector implements IncidentDetector {

    private final int windowSize;
    private final double threshold;

    public RollingZScoreDetector(int windowSize, double threshold) {
        this.windowSize = windowSize;
        this.threshold = threshold;
    }

    public List<Anomaly> detect(List<MetricPoint> metrics) {
        if (metrics == null || metrics.isEmpty()) {
            return List.of();
        }

        // Group by metric name
        Map<String, List<MetricPoint>> grouped = metrics.stream()
                .collect(Collectors.groupingBy(MetricPoint::name));

        List<Anomaly> allAnomalies = new ArrayList<>();
        for (Map.Entry<String, List<MetricPoint>> entry : grouped.entrySet()) {
            allAnomalies.addAll(detectForMetric(entry.getValue()));
        }
        return allAnomalies;
    }

    private List<Anomaly> detectForMetric(List<MetricPoint> points) {
        List<Anomaly> anomalies = new ArrayList<>();
        if (points.size() <= windowSize) {
            return anomalies;
        }

        // Points must be sorted by timestamp for rolling window to make sense
        List<MetricPoint> sorted = points.stream()
                .sorted((a, b) -> a.timestamp().compareTo(b.timestamp()))
                .toList();

        for (int i = windowSize; i < sorted.size(); i++) {
            MetricPoint current = sorted.get(i);
            List<MetricPoint> window = sorted.subList(i - windowSize, i);

            double mean = calculateMean(window);
            double stdDev = calculateStdDev(window, mean);

            double zScore = 0.0;
            if (stdDev > 0) {
                zScore = (current.value() - mean) / stdDev;
            }

            if (Math.abs(zScore) > threshold) {
                anomalies.add(new Anomaly(current.name(), current.timestamp(), current.value(), zScore));
            }
        }

        return anomalies;
    }

    private double calculateMean(List<MetricPoint> window) {
        double sum = 0;
        for (MetricPoint p : window) {
            sum += p.value();
        }
        return sum / window.size();
    }

    private double calculateStdDev(List<MetricPoint> window, double mean) {
        double sumSqDiff = 0;
        for (MetricPoint p : window) {
            sumSqDiff += Math.pow(p.value() - mean, 2);
        }
        return Math.sqrt(sumSqDiff / window.size());
    }
}
