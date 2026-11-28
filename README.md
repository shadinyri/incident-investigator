# incident-investigator

An incident investigation framework in Java 21.

## Package Architecture

The project is structured into four core packages under `com.incidentinvestigator`:

- **`generator`** (`com.incidentinvestigator.generator`): Generates synthetic incidents, telemetry, logs, or environment anomalies.
- **`detector`** (`com.incidentinvestigator.detector`): Detects and surfaces anomalous events and triggers alerts.
- **`agent`** (`com.incidentinvestigator.agent`): Autonomous or semi-autonomous investigation agent logic.
- **`eval`** (`com.incidentinvestigator.eval`): Evaluates investigation accuracy, diagnosis quality, and benchmarks.

## Prerequisites

- **Java**: OpenJDK 21 or later
- **Maven**: 3.9.0 or later

## Building and Testing

Compile and run tests:

```bash
mvn clean test
```

Package the application JAR:

```bash
mvn clean package
```
