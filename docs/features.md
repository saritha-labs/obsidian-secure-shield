---
title: Security Features and Integration
---

# Security Features and Integration

This page lists the security features in the app and where they live in the code.
Each card links to a page with full detail.

<div class="card-grid">
  <a class="card" href="showcase.html"><div class="card-title">Security Tour</div><div class="card-desc">Threat to control to proof table and seven layers.</div></a>
  <a class="card" href="SECURITY-MATRIX.html"><div class="card-title">Security Matrix</div><div class="card-desc">Full control list with status and gaps.</div></a>
  <a class="card" href="OWASP-API-TOP10.html"><div class="card-title">OWASP API Top 10</div><div class="card-desc">Mapping of each OWASP risk to a control.</div></a>
  <a class="card" href="PAYMENT-SECURITY.html"><div class="card-title">Payment Security</div><div class="card-desc">Token-only cards, SCA, webhooks, refunds.</div></a>
</div>

## Application and API layer

- **JWT filter chain** — `security/` package; HMAC-signed tokens, short access token, refresh rotation, revocation list. Tested by `SessionFlowIT`, `AuthFlowIT`.
- **API key path** — service callers with `ROLE_SERVICE`. Tested by `AuthFlowIT`.
- **Cookie session flow** — session-fixation protection, one-session limit. Tested by `AuthFlowIT`.
- **TOTP MFA (RFC 6238)** — `security/TotpService.java`, replay-safe window. Tested by `AuthFlowIT`.
- **Login lockout** — counter in the shared store, member suspension. `security/LoginAttemptService.java`. Tested by `TotpAndRateLimiterSpec`.
- **Rate limit** — fixed window counted in the shared store, holds across instances. `security/RateLimitFilter.java`, `security/SharedRateLimiter.java`. Tested by `TotpAndRateLimiterSpec`, `RedisStoreIT`.
- **CORS, CSRF (cookie flow only), security headers, request size cap, idempotency, API versioning, correlation ids** — tested by `FilterLayerSpec`, `DtoValidationSpec`.

## Data and persistence layer

- **AES-256-GCM field encryption** — `security/FieldEncryptor.java` at converter level. Tested by `SecurityLayersIT`.
- **BCrypt cost 12** and masking in every response DTO. `security/Masking.java`. Tested by `MaskingSpec`.
- **Parameterized JPA and native queries only.**
- **Soft delete plus GDPR erasure** — anonymizes instead of ghost row.
- **Flyway is the only schema source**; Hibernate validates and never alters.
- **Row-level security sample** — `sql/rls.sql`.

## Domain layer

- **No setters on sensitive fields.** Invariants live on the object: `canBorrow`, `isMinor`, `recordPayment`, `registerGuardian`, `anonymizeForErasure`.
- **Immutable `Money` value object** — no float arithmetic on fines.
- **`@Pii` classification annotation** so a new field is flagged on purpose.

## Transactions and concurrency layer

- **Money path uses `SERIALIZABLE` with retry.** Tested by `PaymentServiceSpec`.
- **Checkout locks the copy with `SELECT ... FOR UPDATE`.** Tested by `LoanServiceSpec`.
- **Database lock across instances** for card payments (`payment_locks` table, primary key, expiry). Tested by `JdbcDistributedLockSpec`.

## Infrastructure layer

- **Secrets only from the environment**; `.env.example` lists every name.
- **Non-root, read-only container filesystem.** See `Dockerfile`.
- **Kubernetes manifests** — namespace, probes, PodDisruptionBudget, HPA, NetworkPolicy. `deploy/k8s/app.yaml`.
- **Actuator closed** — health and probes public; metrics need HTTP Basic plus `ADMIN`.
- **Hikari pool tuned** with leak detection.
- **Docker Compose** runs PostgreSQL, Redis and the app with the `postgres` profile.

## Observability and audit layer

- **Every request gets `X-Correlation-Id`, a `traceId` (Micrometer OTel bridge) and rate-limit headers.** Tested by `AuditServiceSpec`, `AdminFlowIT`.
- **RFC 7807 error bodies carry both ids.**
- **Audit rows are durable** in the database, not only in the log. `service/AuditService.java`.

## Payments layer

- **Provider SPI** with a mock (default) and an HTTP provider (timeout, retry, circuit breaker, key from env).
- **Token-only card handling**, 3-D Secure challenge above a threshold.
- **Refunds capped at the captured amount**, automatic compensation when settlement fails.
- **Reconciliation endpoint** against the provider report.
- **Forged callback protection** — HMAC-SHA256 over `timestamp.body`, constant-time compare, 5-minute window, event-id replay guard. `security/WebhookSignatureVerifier.java`. Tested by `PaymentWebhookServiceSpec`.

## How to verify

```bash
./gradlew check integrationTest       # Checkstyle + 252 unit + 55 IT + JaCoCo
./gradlew bootRun                     # http://localhost:8080/actuator/health
```

See the [security tour](showcase.html) for real terminal output and JaCoCo screenshots.
