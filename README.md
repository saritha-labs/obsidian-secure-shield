# obsidian-secure-shield

A Spring Boot 3.4 / Java 21 Gradle service that demonstrates every security layer
of a production-style API. It follows the same layout as the
`library-management-service` reference project: Java domain and security code,
Lombok, Checkstyle, JaCoCo, Groovy/Spock unit tests, and a separate Groovy
integration-test source set driven by `WebTestClient`/`MockMvc`.

The domain is a small library system so each control protects a real object:
member PII, fines, loans and staff roles.

**Short security tour: [SECURITY-SHOWCASE.md](SECURITY-SHOWCASE.md).**

## Project structure

```
obsidian-secure-shield/
├── build.gradle
├── settings.gradle
├── checkstyle.xml
├── lombok.config
├── gradlew / gradlew.bat
├── gradle/wrapper/
├── Dockerfile
├── docker-compose.yml
├── .env.example
├── .github/workflows/ci.yml
├── deploy/k8s/app.yaml
├── docs/
│   ├── SECURITY-MATRIX.md
│   ├── OWASP-API-TOP10.md
│   ├── PAYMENT-SECURITY.md
│   ├── openapi.yaml
│   └── sql/rls.sql
├── scripts/demo.sh
└── src/
    ├── main/
    │   ├── java/com/obsidiansecureshield/
    │   │   ├── ShieldApplication.java
    │   │   ├── config/          SecurityConfig, AuditingConfig, PiiEncryptionConfig,
    │   │   │                    WebClientConfig, DemoDataSeeder
    │   │   ├── domain/          Member, Money, Role, Pii, InputSanitizer, events,
    │   │   │                    PaymentTransaction, PaymentMethod, Refund
    │   │   ├── dto/             request/response records
    │   │   ├── entity/          BookCopy, Loan (JPA)
    │   │   ├── exception/       ApiException, GlobalExceptionHandler
    │   │   ├── payment/         provider SPI, mock/HTTP providers, JDBC lock
    │   │   ├── repository/      Spring Data JPA repositories
    │   │   ├── security/        filter chain helpers, JWT, TOTP, rate limiting,
    │   │   │                    masking, PII encryption, card guard, webhook HMAC
    │   │   ├── service/         AuthService, MemberService, LoanService,
    │   │   │                    PaymentService, CardPaymentService,
    │   │   │                    PaymentWebhookService, AuditService
    │   │   ├── utils/           WebClientUtils
    │   │   └── controller/      REST controllers (v1, v2 and payment)
    │   └── resources/
    │       ├── application.yml
    │       ├── application-postgres.yml
    │       └── db/migration/   Flyway schema (H2 and PostgreSQL)
    ├── test/groovy/com/obsidiansecureshield/
    │   ├── config/ConfigLayerSpec.groovy
    │   ├── controller/ControllerLayerSpec.groovy, PaymentControllerSpec.groovy
    │   ├── domain/DomainInvariantSpec.groovy, PaymentStateSpec.groovy,
    │   │          MemberLifecycleSpec.groovy
    │   ├── dto/DtoValidationSpec.groovy
    │   ├── entity/EntitySpec.groovy
    │   ├── exception/GlobalExceptionHandlerSpec.groovy
    │   ├── payment/MockPaymentProviderSpec.groovy, JdbcDistributedLockSpec.groovy
    │   ├── architecture/ArchitectureSpec.groovy
    │   ├── security/FilterLayerSpec.groovy, IdentityLayerSpec.groovy,
    │   │              MaskingSpec.groovy, TotpAndRateLimiterSpec.groovy,
    │   │              PaymentSecuritySpec.groovy, SharedStateStoreSpec.groovy
    │   ├── service/AuthServiceSpec.groovy, MemberServiceSpec.groovy,
    │   │           LoanServiceSpec.groovy, PaymentServiceSpec.groovy,
    │   │           CardPaymentServiceSpec.groovy, PaymentWebhookServiceSpec.groovy,
    │   │           AuditServiceSpec.groovy
    │   └── utils/WebClientUtilsSpec.groovy
    └── integration-test/
        ├── groovy/com/obsidiansecureshield/
        │   ├── AbstractIT.groovy
        │   ├── AdminFlowIT.groovy
        │   ├── AuthFlowIT.groovy
        │   ├── ComplianceFlowIT.groovy
        │   ├── LoanFlowIT.groovy
        │   ├── MemberApiIT.groovy
        │   ├── MemberFlowIT.groovy
        │   ├── PaymentFlowIT.groovy
        │   ├── SharedStateIT.groovy
        │   ├── SecurityLayersIT.groovy
        │   └── SessionFlowIT.groovy
        └── resources/
```

## Build and checks

```bash
# Compile
./gradlew compileJava

# Code style
./gradlew checkstyleMain

# Unit tests (Groovy/Spock)
./gradlew test

# Integration tests (Spock, in-memory H2, no Docker needed)
./gradlew integrationTest

# Everything: Checkstyle + unit tests (with the architecture rules) + JaCoCo
./gradlew check

# Before a release: full suite
./gradlew check integrationTest

# Coverage reports
# build/reports/jacoco/test/html/index.html
# build/reports/jacoco/integrationTestReport/html/index.html
```

Current coverage: the unit suite gives **78.5% lines, 72.0% branches** and the
integration suite gives **80.1% lines, 58.0% branches** (DTO, domain and entity
packages excluded, as in the reference build).

The PostgreSQL and Redis tests use Testcontainers. Docker must be running for
them; without Docker they are skipped, not failed.

## Run it

```bash
./gradlew bootRun
# open http://localhost:8080/actuator/health
```

- The schema comes from Flyway (`src/main/resources/db/migration`) and Hibernate
  only validates it. Local default is in-memory H2.
- `docker compose up` runs PostgreSQL, Redis and the app with the `postgres`
  profile and shared state in Redis.
- Metrics are on `/actuator/prometheus` (ADMIN); probes are
  `/actuator/health/liveness` and `/actuator/health/readiness`.
- Every request gets an `X-Correlation-Id`, a `traceId` and rate-limit headers.
  Errors return RFC 7807 JSON with both ids.
- Hikari pool configured in `application.yml` (size 10, 5s timeout, leak
  detection at 2s).
- Demo users are seeded with password `DemoPass!2026`:

| user      | role      | notes                          |
|-----------|-----------|--------------------------------|
| admin     | ADMIN     | audit view, role changes       |
| librarian | LIBRARIAN | member list, fine payments     |
| alice     | MEMBER    | 4.00 USD fine, PII on file     |
| minor     | MEMBER    | needs a guardian to borrow     |
| suspect   | MEMBER    | SUSPENDED, hidden from staff list |

- Demo API key: `svc_2d4ba4ff9593463214d7d57e22bfe3a5` (client `reporting-service`).
- Demo secrets are dev-only defaults. Set `SHIELD_JWT_SECRET`, `SHIELD_PII_KEY`,
  `SHIELD_API_KEYS`, `SHIELD_PAYMENTS_WEBHOOK_SECRET` in the environment for
  anything else. See `.env.example`.

Run the guided demo:

```bash
./gradlew bootRun          # terminal 1
./scripts/demo.sh          # terminal 2
```

## Configuration

- `application.yml` — main configuration with `default` and `it` profiles.
- Profile `postgres` (`application-postgres.yml`) — PostgreSQL, Redis, JDBC shared
  state, demo data off. Every value comes from the environment.
- Profile `it` — integration-test database (`jdbc:h2:mem:shield-it`), relaxed rate
  limits, separate Hikari pool. The same Flyway files run here and in PostgreSQL,
  so a broken migration fails the test suite.
- `shield.state.store` — `memory` (one process, dev), `jdbc` (database, several
  instances without Redis) or `redis`. It holds idempotency keys, revoked token
  ids, login counters and the rate-limit counter. With `jdbc` or `redis` the
  limit holds for every instance behind the load balancer.
- `SharedRateLimiter` — fixed window per client (API key or IP). The window
  number is part of the key, so a new window starts a new count. The window
  length is capacity divided by refill per second.
- `lombok.config` — logger field is `L`; Lombok adds `@Generated` to generated code.
- `checkstyle.xml` — 120-column limit, no star imports, naming and whitespace rules.
- `WebClientConfig` / `WebClientUtils` — outbound HTTP client; the correlation-id
  filter keeps the `X-Correlation-Id` header on downstream calls.

## Testing

- Unit tests: Groovy/Spock under `src/test/groovy/` (252 tests), grouped per
  layer: `controller/ControllerLayerSpec`, `service/*Spec`, `security/FilterLayerSpec`,
  `security/IdentityLayerSpec`, `exception/GlobalExceptionHandlerSpec`,
  `config/ConfigLayerSpec`, `domain/*Spec`, `entity/EntitySpec`, `dto/DtoValidationSpec`,
  `utils/WebClientUtilsSpec`.
- Integration tests: Groovy/Spock under `src/integration-test/groovy/` (55 tests)
  with `AbstractIT.groovy` as the shared base.
- `PostgresSchemaIT` and `RedisStoreIT` run on Testcontainers against real
  PostgreSQL 16 and Redis 7: Flyway, the JPA mapping check, the JDBC store, the
  shared rate limit and the expired-row cleanup.
- `SecurityLayersIT` exercises the whole filter chain with `MockMvc`: headers,
  correlation id, JWT, API keys, ownership, rate limit, lockout, MFA, session
  CSRF, idempotency, encryption at rest, GDPR erasure and API versioning.
- `MemberApiIT` runs the same API over real HTTP with `WebTestClient`.
- `AuthFlowIT` covers refresh-token rotation, logout, the CSRF endpoint and
  disabling MFA.
- `MemberFlowIT` covers create, validation, role checks and erasure.
- `LoanFlowIT` covers checkout, loan list, return by owner and by staff, and an
  unavailable copy.
- `ComplianceFlowIT` covers consent and the subject access export.
- `AdminFlowIT` covers audit, role change and security posture.
- `SessionFlowIT` covers session logout.
- `PaymentFlowIT` covers card tokenizing, a captured charge, idempotent replay,
  decline, 3-D Secure challenge, refund, card-data rejection, webhook signature
  and replay, ownership and reconciliation.
- All specs share one Spring context and one H2 instance (schema from Flyway), so
  every test uses its own usernames and idempotency keys.

## Where each layer lives

Full mapping, including the items that are documented rather than runnable here:
[docs/SECURITY-MATRIX.md](docs/SECURITY-MATRIX.md).
OWASP API Security Top 10: [docs/OWASP-API-TOP10.md](docs/OWASP-API-TOP10.md).

### 1. Application / API level
- Spring Security filter chain, stateless JWT (access + refresh), API key auth,
  session flow with fixation protection and one-session limit: `config/SecurityConfig.java`,
  `security/ApiKeyAuthenticationFilter.java`, `controller/SessionController.java`.
- TOTP MFA (RFC 6238), login lockout that suspends the member: `security/TotpService.java`,
  `security/LoginAttemptService.java`, `service/AuthService.java`.
- RBAC (`hasRole`), ABAC/ownership (`@PostAuthorize`), method security (`@PostFilter`):
  `controller/MemberController.java`.
- Rate limiting (fixed window, counted in the shared store), CORS, CSRF (cookie
  flow only), security headers, request size cap, correlation ids, idempotency
  keys, API versioning: `security/*Filter.java`, `security/SharedRateLimiter.java`.
- Bean Validation on every request DTO: `dto/*Request.java`, `exception/GlobalExceptionHandler.java`.

### 2. Data / persistence level
- AES-256-GCM field encryption for `governmentIdNumber` and `accessibilityNotes`:
  `security/PiiEncryptionConverter.java`, `security/FieldEncryptor.java`.
- BCrypt cost 12; `passwordHash`/`mfaSecret` never serialized: `domain/Member.java`,
  response DTOs only.
- Masking of PII in responses: `security/Masking.java`.
- Parameterized JPA/native queries only: `repository/*.java`.
- Soft delete + GDPR erasure, JPA auditing (`@CreatedBy`, `@LastModifiedBy`,
  `@Version`): `domain/Member.java`, `config/AuditingConfig.java`.
- Row-level isolation sample for PostgreSQL: `docs/sql/rls.sql`.

### 3. Domain level
- Private state, no setters for sensitive fields, invariants in `domain/Member.java`:
  `canBorrow`, `isMinor`, `recordPayment`, `registerGuardian`, `anonymizeForErasure`.
- Immutable `Money` value object: `domain/Money.java`.
- PII classification annotation `@Pii`; input sanitizing and E.164 phone
  normalization: `domain/Pii.java`, `domain/InputSanitizer.java`.
- Security domain events for the audit trail: `domain/MemberSecurityEvent.java`,
  `service/AuditService.java`.

### 4. Transaction / concurrency level
- `SERIALIZABLE` payment transaction with retry on concurrency failure:
  `service/PaymentService.java`.
- Pessimistic lock (`SELECT ... FOR UPDATE`) for checkout, check and mutation in
  one transaction: `service/LoanService.java`, `repository/BookCopyRepository.java`.
- Optimistic locking with `@Version`: `domain/Member.java`.
- Consistent lock order (copy first, then loan insert); retry loop documented for
  serialization failures.
- Database lock across instances for card payments: `payment/JdbcDistributedLock.java`
  (`payment_locks` table, primary key on the key, expiry so a crash releases it).

### 5. Infrastructure / DevOps level
- Secrets from environment, never in code: `application.yml`, `.env.example`.
- Versioned schema with Flyway; Hibernate validates it and never alters it.
- PostgreSQL profile, Redis, health checks: `application-postgres.yml`,
  `docker-compose.yml`.
- Non-root, read-only container: `Dockerfile`, `docker-compose.yml`.
- Kubernetes: namespace object, startup/liveness/readiness probes, PodDisruption
  Budget, HorizontalPodAutoscaler, NetworkPolicy: `deploy/k8s/app.yaml`.
- Actuator restricted: health and probes public; metrics, Prometheus and every
  other endpoint need HTTP Basic + ADMIN.
- CI: build, unit and integration tests, Checkstyle, JaCoCo, Semgrep SAST,
  Gitleaks secret scan, Trivy image and dependency scan: `.github/workflows/ci.yml`.
- Architecture rules run as unit tests, so a layering mistake fails the build:
  `test/groovy/com/obsidiansecureshield/architecture/ArchitectureSpec.groovy`.
- API contract: `docs/openapi.yaml`. Served live at `/swagger-ui.html` when the app runs.
- TLS, WAF, Vault, tracing and SIEM shipping: commands and configuration in the
  matrix.

### 6. Compliance
- OWASP API Top 10 mapping, GDPR export/consent/erasure endpoints, retention and
  backup notes: `controller/ComplianceController.java`, `docs/`.

### 7. Payment security (card payments)
Full detail: [docs/PAYMENT-SECURITY.md](docs/PAYMENT-SECURITY.md).
- The service accepts only a provider token, never a card number. `CardDataGuard`
  rejects a 13-19 digit Luhn value, and the DTO pattern enforces `tok_`.
- Provider boundary: `payment/PaymentProvider`, `MockPaymentProvider` (default)
  and `HttpPaymentProvider` (WebClient, 10s timeout, retry and circuit breaker,
  API key from the environment).
- Idempotency: a unique `idempotency_key` on the payment ledger replays the first
  response and blocks a double charge, including across instances.
- 3-D Secure: a charge above `shield.payments.sca-threshold` returns
  `REQUIRES_ACTION` with a challenge URL and settles only after a valid challenge.
- Refunds: staff only, capped at the refundable amount, own row per refund, and
  the fine debt is restored with a serializable transaction.
- Webhooks: HMAC-SHA256 over `timestamp.body`, constant-time compare, 5-minute
  tolerance and a durable event-id replay guard.
- Compensation: a captured charge that cannot be settled is refunded at once.
- Reconciliation: `GET /api/v1/admin/payments/reconciliation` compares the ledger
  with the provider settlement report.
- Card data stays with the provider; this service is outside PCI-DSS card-data scope.

## Endpoint map

| method | path | access |
|---|---|---|
| POST | `/api/v1/auth/login` | public (password + optional TOTP) |
| POST | `/api/v1/auth/refresh` | public (refresh token) |
| POST | `/api/v1/auth/logout` | authenticated |
| GET | `/api/v1/auth/csrf` | public (cookie flow token) |
| POST | `/api/v1/auth/mfa/enroll` / `activate` | authenticated |
| GET | `/api/v1/members/me` | authenticated |
| GET | `/api/v1/members/{username}` | self or LIBRARIAN/ADMIN |
| GET | `/api/v1/members` | LIBRARIAN/ADMIN, suspended filtered by `@PostFilter` |
| POST | `/api/v1/members` | ADMIN |
| POST | `/api/v1/members/{u}/fines/payments` | LIBRARIAN/ADMIN, idempotent |
| POST | `/api/v1/payments/methods` | authenticated, provider token only |
| GET / DELETE | `/api/v1/payments/methods` / `{id}` | self |
| POST | `/api/v1/payments` | self, `Idempotency-Key` required |
| GET | `/api/v1/payments` / `{id}` | self (history / one payment) |
| POST | `/api/v1/payments/{id}/confirm` | self (3-D Secure challenge) |
| POST | `/api/v1/payments/{id}/refunds` | LIBRARIAN/ADMIN, capped at captured amount |
| POST | `/api/v1/payments/webhook` | public, HMAC signature required |
| GET | `/api/v1/admin/payments/reconciliation` | ADMIN |
| DELETE | `/api/v1/members/{u}` | ADMIN or self (GDPR erasure) |
| POST | `/api/v1/loans/checkout` | LIBRARIAN/ADMIN |
| POST | `/api/v1/loans/{id}/return` | owner or staff |
| GET | `/api/v1/members/me/loans` | self |
| GET | `/api/v1/service/ping` | API key only (`ROLE_SERVICE`) |
| POST | `/api/v1/session/login` | public + CSRF, cookie session |
| GET | `/api/v1/compliance/me/export` | self (full PII, subject access) |
| PUT | `/api/v1/compliance/me/consent` | self |
| DELETE | `/api/v1/compliance/me` | self (erasure) |
| GET | `/api/v1/admin/audit` | ADMIN |
| GET | `/api/v1/admin/security-posture` | ADMIN |
| GET | `/api/v2/members/me` | authenticated, non-deprecated version |

## Things to know before using this as a template

- JWT is HMAC-signed so the demo runs with one process. For Keycloak/Auth0,
  replace the `NimbusJwtEncoder`/`JwtDecoder` with a JWKS-backed decoder and set
  `issuer-uri`; the role converter reads a `roles` claim.
- Idempotency keys, revoked token ids, login counters and the rate-limit
  counter sit behind `SharedStateStore`. Use `jdbc` or `redis` when you run more
  than one instance. The `memory` store only fits one process.
- Keep a limit in the gateway too. The app limit protects the app; the gateway
  limit also protects the app from traffic it never sees.
- The provider mock and the demo seeder are for local use.
- The audit trail is durable in `audit_events`, but it is not shipped to a SIEM
  by itself; forward the log line to your platform.
- Tracing is wired in (Micrometer OTel bridge). Every log line and problem
  response carries `traceId`. Set `SHIELD_OTLP_ENABLED=true` and
  `SHIELD_OTLP_ENDPOINT` to send spans to a collector. Sampling defaults to 0.1.
- TLS terminates at the edge; `docker-compose.yml` and the matrix show how to add
  HTTPS/mTLS locally.
- Spock needs `@ContextConfiguration` next to `@SpringBootTest` in `AbstractIT`:
  spock-spring 2.3 cannot detect Spring's `@BootstrapWith` meta-annotation on
  Spring Framework 6.2, so the annotation keeps Spring support switched on.
- No UI is included; nothing here was visually reviewed.
