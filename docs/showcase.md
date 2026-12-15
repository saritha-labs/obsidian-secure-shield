# Security Showcase for a Spring Boot API

A working Spring Boot 3.4 / Java 21 API that shows **how to build security in**, not
just how to describe it. Every control has code and a test that proves it fails
closed.

The domain is a small library system (members, PII, fines, loans, staff roles), so
each control protects a real object instead of a toy.

> This page is the short tour, and it includes real terminal output and JaCoCo
> screenshots. The reference material is in
> [README.md](https://github.com/saritha-labs/obsidian-secure-shield/blob/main/README.md), [Security matrix](SECURITY-MATRIX.html),
> [OWASP API Top 10 mapping](OWASP-API-TOP10.html) and
> [Payment security](PAYMENT-SECURITY.html).

---

## At a glance

| | |
|---|---|
| Language / stack | Java 21, Spring Boot 3.4, Spring Security 6, JPA, Flyway |
| Security code | 21 classes in `security/`, 6 servlet filters, 7 security unit specs |
| Tests | **252 unit tests, 55 integration tests, 0 skipped** |
| Coverage | **78.5% lines / 72.0% branches** (unit), **80.1% / 58.0%** (integration) |
| Architecture | Layer rules run as tests (ArchUnit), a layering mistake fails the build |
| Infrastructure | Non-root read-only container, k8s probes + PDB + HPA + NetworkPolicy |
| Pipeline | Checkstyle, JaCoCo, Semgrep SAST, Gitleaks, Trivy |
| Card data | Never stored — provider token only, outside PCI-DSS scope |
| Build | `./gradlew check integrationTest` → BUILD SUCCESSFUL |

---

## Threat → control → proof

This is the shape of the work. Each row is a real attack and the code that stops it.

| Threat | Control | Where | Proof |
|---|---|---|---|
| Stolen or forged token | HMAC-signed JWT, short access token, refresh rotation, revocation list | `security/TokenService.java` | `SessionFlowIT`, `AuthFlowIT` |
| Brute force on login | Login counter in the shared store, lockout, member suspension | `security/LoginAttemptService.java` | `TotpAndRateLimiterSpec` |
| Stolen password only | TOTP MFA (RFC 6238), replay-safe window | `security/TotpService.java` | `AuthFlowIT` |
| Privilege escalation | RBAC (`hasRole`), ABAC ownership (`@PostAuthorize`), list filtering (`@PostFilter`) | `controller/MemberController.java` | `SecurityLayersIT` |
| Traffic flood / cost attack | Fixed-window rate limit **counted in the shared store**, so it holds across instances | `security/RateLimitFilter.java`, `security/SharedRateLimiter.java` | `TotpAndRateLimiterSpec`, `RedisStoreIT` |
| Double charge on retry | Unique `idempotency_key`, first response replayed, durable across instances | `security/IdempotencyFilter.java` | `PaymentFlowIT` |
| Leaked card number | Token pattern enforced, Luhn check rejects a PAN, card data never logged | `security/CardDataGuard.java` | `PaymentControllerSpec` |
| Forged payment callback | HMAC-SHA256 over `timestamp.body`, constant-time compare, 5-minute window, event-id replay guard | `security/WebhookSignatureVerifier.java` | `PaymentWebhookServiceSpec` |
| PII leak in a dump | AES-256-GCM field encryption, masking in responses, `passwordHash`/`mfaSecret` never serialized | `security/FieldEncryptor.java`, `security/Masking.java` | `MaskingSpec`, `SecurityLayersIT` |
| Race on the money path | `SERIALIZABLE` transaction with retry, `SELECT … FOR UPDATE`, `@Version` | `service/PaymentService.java`, `service/LoanService.java` | `PaymentServiceSpec`, `JdbcDistributedLockSpec` |
| Silent breach | Durable `audit_events` table, security domain events, correlation id + trace id on every request and error body | `service/AuditService.java`, `security/CorrelationIdFilter.java` | `AuditServiceSpec`, `AdminFlowIT` |
| Huge or malformed input | Request size cap, Bean Validation on every DTO, sanitizing, E.164 phone normalizing | `security/RequestSizeFilter.java`, `domain/InputSanitizer.java` | `DtoValidationSpec`, `FilterLayerSpec` |

---

## The seven layers

### 1. Application and API

- Stateless JWT filter chain plus a separate API-key path for service callers
  (`ROLE_SERVICE`), and a cookie session flow with session-fixation protection
  and a one-session limit.
- TOTP MFA, login lockout, refresh-token rotation, logout with revocation.
- Rate limit, CORS, CSRF (cookie flow only), security headers, request size cap,
  idempotency, API versioning, correlation ids.
- The filter order is fixed and tested; a missing header is a failed request, not
  a warning.

### 2. Data and persistence

- AES-256-GCM encryption for `governmentIdNumber` and `accessibilityNotes` at the
  converter level, so a direct SQL dump shows ciphertext.
- BCrypt cost 12. Masking in every response DTO.
- Parameterized JPA and native queries only.
- Soft delete plus GDPR erasure, which anonymizes instead of leaving a ghost row.
- Flyway is the only schema source; Hibernate validates and never alters.
- Sample row-level security policy for PostgreSQL in `sql/rls.sql`.

### 3. Domain

- No setters on sensitive fields. Invariants live on the object:
  `canBorrow`, `isMinor`, `recordPayment`, `registerGuardian`,
  `anonymizeForErasure`.
- Immutable `Money` value object — no float arithmetic on fines.
- `@Pii` classification annotation so a new field is flagged on purpose.

### 4. Transactions and concurrency

- The money path uses `SERIALIZABLE` with retry.
- Checkout locks the copy with `SELECT … FOR UPDATE` and holds one lock order.
- Card payments also take a **database lock across instances**
  (`payment_locks`, primary key, expiry so a crash releases it).

### 5. Infrastructure

- Secrets only from the environment; `.env.example` lists every name.
- Non-root, read-only container filesystem.
- Kubernetes: namespace, startup/liveness/readiness probes, PodDisruptionBudget,
  HorizontalPodAutoscaler, NetworkPolicy.
- Actuator is closed: health and probes are public; metrics need HTTP Basic plus
  `ADMIN`.
- Hikari pool tuned with leak detection.
- Docker Compose runs PostgreSQL, Redis and the app with the `postgres` profile.

### 6. Observability and audit

- Every request gets `X-Correlation-Id`, a `traceId` (Micrometer OTel bridge) and
  rate-limit headers (`X-RateLimit-Remaining`, `Retry-After`).
- RFC 7807 error bodies carry both ids, so a support ticket points at one trace.
- Audit rows are durable in the database, not only in the log.

### 7. Payments

- Provider SPI with a mock (default) and an HTTP provider (timeout, retry,
  circuit breaker, key from env).
- Token-only card handling, 3-D Secure challenge above a threshold, refunds capped
  at the captured amount, automatic compensation when settlement fails,
  and a reconciliation endpoint against the provider report.

---

## How to check it yourself

```bash
./gradlew check integrationTest       # Checkstyle + 252 unit + 55 IT + JaCoCo
./gradlew bootRun                     # http://localhost:8080/actuator/health
./scripts/demo.sh                     # guided tour of the flows
```

Try the rate limit with a small budget:

```bash
SHIELD_RATE_LIMIT_CAPACITY=3 SHIELD_RATE_LIMIT_REFILL=1 ./gradlew bootRun
# then repeat a call: remaining 2, 1, 0, then HTTP 429 with Retry-After: 1
# the 429 body contains "traceId":"…"
```

Demo users: `admin`, `librarian`, `alice`, `minor`, `suspect` — password
`DemoPass!2026`. Demo API key: `svc_2d4ba4ff9593463214d7d57e22bfe3a5`.

---

## Evidence from a real run

This section shows output from this repository on this machine, not a mock-up.

### 1. The rate limit stops a burst

Start with a small budget: `SHIELD_RATE_LIMIT_CAPACITY=3 SHIELD_RATE_LIMIT_REFILL=1`,
which gives 3 requests per 3 seconds. Then send four requests:

```text
=== request 1 ===
HTTP/1.1 401                                  # no token, so the request is rejected
X-Correlation-Id: demo-429
X-RateLimit-Remaining: 2                      # the budget falls with every call

=== request 2 ===
HTTP/1.1 401
X-RateLimit-Remaining: 1

=== request 3 ===
HTTP/1.1 401
X-RateLimit-Remaining: 0

=== request 4 ===
HTTP/1.1 429
X-Correlation-Id: demo-429
X-RateLimit-Remaining: 0
Retry-After: 1
Content-Type: application/problem+json;charset=UTF-8

{"type":"about:blank","title":"Too Many Requests","status":429,
 "detail":"Rate limit exceeded. Slow down and retry.",
 "path":"/api/v1/members/me","correlationId":"demo-429",
 "traceId":"25e35c0747982850f994cdc5c772729c",
 "timestamp":"2026-12-14T09:00:53.273910Z"}
```

What this shows:

- The counter is visible to the client and it drops for each call.
- The 4th call gets `429` and a `Retry-After` header.
- The error is RFC 7807 JSON, and it carries both the correlation id and the
  trace id. A support ticket can point at one trace.

A few repeated security headers are left out of this excerpt. The full capture is
in [docs/evidence/rate-limit-429.html](evidence/rate-limit-429.html).

### 2. The trace id reaches the log

The log pattern is `[correlationId] [traceId]`. These two lines came from a
successful login and from a refused login in the same run:

```text
2026-12-14 14:31:04.964 INFO  [demo-trace]  [6b5fcdcf130d25e3f17f58d68eadbcba] c.o.service.AuditService - security audit event
2026-12-14 14:31:54.169 INFO  [demo-denied] [29c1d7828bc5cf884e8b2e0818a95574] c.o.service.AuditService - security audit event
```

The second request sent `"password":"wrong-password"` and got `401`. Both events
are in the audit trail, and the correlation id ties each log line to the request
that caused it. The same trace id also goes to an OTLP collector when
`SHIELD_OTLP_ENABLED=true`.

Full capture: [docs/evidence/trace-id.html](evidence/trace-id.html).

### 3. Coverage is measured, not claimed

JaCoCo, unit suite — total 78.5% lines, 72.0% branches; the `security` package
sits at 82% / 77%:

![JaCoCo unit coverage report](img/jacoco-unit.png)

JaCoCo, integration suite — total 80.1% lines, 58.0% branches:

![JaCoCo integration coverage report](img/jacoco-integration.png)

Both images are screenshots of `build/reports/jacoco/test/html/index.html` and
`build/reports/jacoco/integrationTestReport/html/index.html` after
`./gradlew check integrationTest`.

---

## Live payment flow (animated)

A full card payment run on a live instance, captured frame by frame. The SCA
threshold was lowered to `1.00` for the demo, so the `4.00` charge triggers
3-D Secure.

![Live payment flow demo](img/demo-flow.gif)

The flow is: login as `alice` and `admin`, tokenize a card with a provider token,
charge `4.00 USD` (returns `REQUIRES_ACTION` with a challenge URL), replay the
same idempotency key (same payment, no second charge), complete the challenge
(`CAPTURED`), refund by `admin` (`SUCCEEDED`), and reject a PAN in the body
(`400 Bad Request`).

The full request and response bodies are in
[docs/evidence/payment-flow.html](evidence/payment-flow.html). You can replay
the whole thing with `./scripts/live-flow.sh`.

---

## What is proven, and what is not

Verified on this machine:

- `./gradlew check integrationTest` → BUILD SUCCESSFUL, 0 skipped.
- The evidence above: a live `429` with `Retry-After`, a trace id in the problem
  body and in a log line, and both JaCoCo reports.
- Testcontainers tests run against real PostgreSQL 16 and Redis 7 (they are
  skipped, not failed, when Docker is absent).
- Live run: rate-limit headers and a 429 with `Retry-After`, trace id in the
  problem body and in the log line, no exporter errors.

Documented but not run here:

- Kubernetes manifests (`deploy/k8s/app.yaml`), the Docker image build and
  `docker-compose.yml`.
- The GitHub Actions workflow.
- The HTTP payment provider: it needs a real account and keys. The mock provider
  is what the tests use.
- TLS, WAF, Vault and SIEM shipping — configuration and commands only, in the
  matrix.

Known limits, stated on purpose:

- JWT is HMAC-signed for a one-process demo. Production swap is a JWKS decoder
  with `issuer-uri`.
- The `memory` shared store fits one instance only. Use `jdbc` or `redis` behind a
  load balancer.
- The app limit protects the app. Keep a limit in the gateway too.
- No UI is included.

---

*Built as a reference for secure API design. Every claim above maps to a file or
a test in this repository.*
