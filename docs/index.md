---
title: Security Showcase for a Spring Boot API
---

# Security Showcase for a Spring Boot API

A working Spring Boot 3.4 / Java 21 API that shows **how to build security in**, not
just how to describe it. Every control has code and a test that proves it fails
closed.

## Explore the features

<div class="card-grid">
  <a class="card" href="features.html"><div class="card-title">Features & Integration</div><div class="card-desc">All security features and where they live in the code.</div></a>
  <a class="card" href="showcase.html"><div class="card-title">Security Tour</div><div class="card-desc">Threat to control to proof, plus seven layers.</div></a>
  <a class="card" href="SECURITY-MATRIX.html"><div class="card-title">Security Matrix</div><div class="card-desc">Full control list with status and gaps.</div></a>
  <a class="card" href="OWASP-API-TOP10.html"><div class="card-title">OWASP API Top 10</div><div class="card-desc">Mapping of each OWASP risk to a control.</div></a>
  <a class="card" href="PAYMENT-SECURITY.html"><div class="card-title">Payment Security</div><div class="card-desc">Token-only cards, SCA, webhooks, refunds.</div></a>
</div>

## Reference and evidence

<div class="card-grid">
  <a class="card" href="https://github.com/saritha-labs/obsidian-secure-shield/blob/main/docs/openapi.yaml"><div class="card-title">API Contract</div><div class="card-desc">OpenAPI spec on GitHub.</div></a>
  <a class="card" href="https://github.com/saritha-labs/obsidian-secure-shield/blob/main/docs/sql/rls.sql"><div class="card-title">Row-Level Security</div><div class="card-desc">PostgreSQL RLS sample on GitHub.</div></a>
  <a class="card" href="evidence/rate-limit-429.html"><div class="card-title">Rate Limit 429</div><div class="card-desc">Captured burst and Retry-After.</div></a>
  <a class="card" href="evidence/trace-id.html"><div class="card-title">Trace Id Log</div><div class="card-desc">Correlation and trace ids in logs.</div></a>
  <a class="card" href="evidence/payment-flow.html"><div class="card-title">Payment Flow</div><div class="card-desc">Full card payment run capture.</div></a>
  <a class="card" href="coverage.html"><div class="card-title">Test Coverage</div><div class="card-desc">100% gate and current measured values.</div></a>
  <a class="card" href="img/jacoco-unit.png"><div class="card-title">JaCoCo Unit</div><div class="card-desc">Unit coverage report screenshot.</div></a>
  <a class="card" href="img/jacoco-integration.png"><div class="card-title">JaCoCo Integration</div><div class="card-desc">Integration coverage report screenshot.</div></a>
  <a class="card" href="img/demo-flow.gif"><div class="card-title">Live Payment Demo</div><div class="card-desc">Animated payment flow.</div></a>
</div>

Source code and build instructions:
[GitHub repository](https://github.com/saritha-labs/obsidian-secure-shield).
