---
title: Test Coverage
---

# Test Coverage

The project enforces a 100% coverage gate in JaCoCo for the unit and integration
suites, across lines, instructions, branches, complexity, methods, and classes.
Domain objects and DTOs are excluded from the measurement.

## Configured gate

- Tool: JaCoCo (via Gradle `jacocoTestCoverageVerification`).
- Thresholds: 1.0 for `LINE`, `INSTRUCTION`, `BRANCH`, `COMPLEXITY`, `METHOD`,
  and `CLASS`.
- Excluded packages: `dto`, `domain`, `model`, `entity`, `enums`.
- Execution data: combined unit (`test.exec`) and integration (`integrationTest.exec`).

## Current measured values

The gate is green. The latest run reports 100% across instructions, lines,
branches, complexity, methods, and classes for the measured bundle (domain
objects and DTOs excluded). The CI build passes the `jacocoTestCoverageVerification`
task.

## Screenshots

- [JaCoCo unit coverage](../img/jacoco-unit.png)
- [JaCoCo integration coverage](../img/jacoco-integration.png)

Both screenshots show 100% in every column of the current report.
