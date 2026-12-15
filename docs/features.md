---
title: Security Features and Integration
---

# Security Features and Integration

This page explains each security feature and how it is wired into the app. Source
links point to the GitHub repository.

## Application and API layer

### JWT filter chain
HMAC-signed tokens with a short access-token lifetime, refresh-token rotation,
and a revocation list. A stateless filter validates each request and sets the
security context. Source:
[TokenService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/TokenService.java).
Tested by `SessionFlowIT` and `AuthFlowIT`.

### API key path
Service callers authenticate with an API key and receive `ROLE_SERVICE`. The key
is validated by a filter that runs before the JWT filter. Source:
[ApiKeyFilter.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/ApiKeyFilter.java).

### Cookie session flow
Session-fixation protection and a one-session limit for browser clients. CSRF
applies only to this flow. Source:
[SecurityConfig.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/config/SecurityConfig.java).

### TOTP MFA
RFC 6238 time-based one-time passwords with a replay-safe window. Source:
[TotpService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/TotpService.java).
Tested by `AuthFlowIT`.

### Login lockout
A counter in the shared store tracks failed logins per account and locks or
suspends the member after a threshold. Source:
[LoginAttemptService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/LoginAttemptService.java).
Tested by `TotpAndRateLimiterSpec`.

### Rate limit
A fixed window counted in the shared store, so the limit holds across instances.
The window number is part of the key. Source:
[RateLimitFilter.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/RateLimitFilter.java)
and
[SharedRateLimiter.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/SharedRateLimiter.java).
Tested by `TotpAndRateLimiterSpec` and `RedisStoreIT`.

### Idempotency
A unique `idempotency_key` stores the first response and replays it on retry,
so a double submit does not double-charge. Source:
[IdempotencyFilter.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/IdempotencyFilter.java).
Tested by `PaymentFlowIT`.

### Other filters
CORS, CSRF (cookie flow only), security headers, request size cap, API
versioning, and correlation ids. Sources in
[security/](https://github.com/saritha-labs/obsidian-secure-shield/tree/main/src/main/java/com/obsidiansecureshield/security).
Tested by `FilterLayerSpec` and `DtoValidationSpec`.

## Data and persistence layer

### Field encryption
AES-256-GCM encryption at the converter level for `governmentIdNumber` and
`accessibilityNotes`, so a direct SQL dump shows ciphertext. Source:
[FieldEncryptor.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/FieldEncryptor.java).
Tested by `SecurityLayersIT`.

### Password hashing and masking
BCrypt cost 12. Masking in every response DTO. Source:
[Masking.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/Masking.java).
Tested by `MaskingSpec`.

### Schema management
Flyway is the only schema source; Hibernate validates and never alters. Source:
[src/main/resources/db/migration](https://github.com/saritha-labs/obsidian-secure-shield/tree/main/src/main/resources/db/migration).

### Row-level security sample
A sample PostgreSQL RLS policy. Source:
[rls.sql](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/docs/sql/rls.sql).

## Domain layer

- No setters on sensitive fields. Invariants live on the object: `canBorrow`,
  `isMinor`, `recordPayment`, `registerGuardian`, `anonymizeForErasure`.
- Immutable `Money` value object — no float arithmetic on fines.
- `@Pii` classification annotation so a new field is flagged on purpose.

Source:
[domain/](https://github.com/saritha-labs/obsidian-secure-shield/tree/main/src/main/java/com/obsidiansecureshield/domain).

## Transactions and concurrency layer

### Money path
`SERIALIZABLE` transaction with retry. Source:
[PaymentService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/service/PaymentService.java).
Tested by `PaymentServiceSpec`.

### Checkout locking
`SELECT ... FOR UPDATE` on the copy, one lock order. Source:
[LoanService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/service/LoanService.java).
Tested by `LoanServiceSpec`.

### Cross-instance lock
Database lock for card payments using the `payment_locks` table, primary key,
expiry so a crash releases it. Source:
[JdbcDistributedLock.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/JdbcDistributedLock.java).
Tested by `JdbcDistributedLockSpec`.

## Infrastructure layer

- Secrets only from the environment; `.env.example` lists every name.
- Non-root, read-only container filesystem. Source:
[Dockerfile](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/Dockerfile).
- Kubernetes manifests: namespace, probes, PodDisruptionBudget, HPA, NetworkPolicy.
  Source:
[deploy/k8s/app.yaml](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/deploy/k8s/app.yaml).
- Actuator closed: health and probes public; metrics need HTTP Basic plus `ADMIN`.
- Hikari pool tuned with leak detection.
- Docker Compose runs PostgreSQL, Redis and the app with the `postgres` profile.

## Observability and audit layer

- Every request gets `X-Correlation-Id`, a `traceId` (Micrometer OTel bridge)
  and rate-limit headers.
- RFC 7807 error bodies carry both ids.
- Audit rows are durable in the database. Source:
[AuditService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/service/AuditService.java).
Tested by `AuditServiceSpec` and `AdminFlowIT`.

## Payments layer

### Provider SPI
Mock provider by default and an HTTP provider with timeout, retry, circuit
breaker, and key from env. Source:
[payment/](https://github.com/saritha-labs/obsidian-secure-shield/tree/main/src/main/java/com/obsidiansecureshield/payment).

### Token-only cards
No raw card data is stored. Token pattern enforced, Luhn check rejects a PAN,
card data never logged. Source:
[CardDataGuard.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/CardDataGuard.java).
Tested by `PaymentControllerSpec`.

### 3-D Secure
Challenge above a threshold. Source:
[PaymentService.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/service/PaymentService.java).

### Webhook verification
HMAC-SHA256 over `timestamp.body`, constant-time compare, 5-minute window,
event-id replay guard. Source:
[WebhookSignatureVerifier.java](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/src/main/java/com/obsidiansecureshield/security/WebhookSignatureVerifier.java).
Tested by `PaymentWebhookServiceSpec`.

### Refunds and compensation
Refunds capped at the captured amount. Automatic compensation when settlement
fails. Reconciliation endpoint against the provider report.

## How to verify

```bash
./gradlew check integrationTest       # Checkstyle + 252 unit + 55 IT + JaCoCo
./gradlew bootRun                     # http://localhost:8080/actuator/health
```

See the [security tour](showcase.html) for real terminal output and JaCoCo
screenshots.
