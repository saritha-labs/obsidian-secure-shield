---
title: Security Showcase for a Spring Boot API
---

# Security Showcase for a Spring Boot API

A working Spring Boot 3.4 / Java 21 API that shows **how to build security in**, not
just how to describe it. Every control has code and a test that proves it fails
closed.

The domain is a small library system (members, PII, fines, loans, staff roles), so
each control protects a real object instead of a toy.

## Start here

- [Security tour (showcase)](showcase.html)
- [Security matrix](SECURITY-MATRIX.html)
- [OWASP API Top 10 mapping](OWASP-API-TOP10.html)
- [Payment security](PAYMENT-SECURITY.html)

## Reference

- [API contract (OpenAPI)](openapi.yaml)
- [Row-level security sample](sql/rls.sql)
- [Evidence captures](evidence/rate-limit-429.txt)
- [Trace id log](evidence/trace-id.log)
- [Payment flow capture](evidence/payment-flow.txt)

## Images

- [JaCoCo unit coverage](img/jacoco-unit.png)
- [JaCoCo integration coverage](img/jacoco-integration.png)
- [Live payment flow demo](img/demo-flow.gif)

Source code and build instructions:
[GitHub repository](https://github.com/saritha-labs/obsidian-secure-shield).
