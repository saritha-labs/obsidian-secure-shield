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

The gate is configured but not yet green. The latest run reported roughly 75%
instructions, 80% lines, 72% branches, 80% complexity, 85% methods, and 85%
classes. About 33 classes still have uncovered branches or lines. The CI build
fails until those gaps are closed.

## Screenshots

The existing screenshots show the last passing report before the 100% gate was
introduced:

- [JaCoCo unit coverage](../img/jacoco-unit.png)
- [JaCoCo integration coverage](../img/jacoco-integration.png)

A new screenshot showing 100% in every column will be added once the gate passes.
No screenshot is fabricated for a result that has not been achieved.
