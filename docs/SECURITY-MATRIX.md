# Security layer matrix

Status legend: **Run** = working endpoint/code with a test or demo step.
**Config** = configuration provided, needs an environment to run. **Doc** = pattern
documented; intentionally not runnable in a single-process demo.

## 1. Application / API level (Spring Security + filters)

| Control | Status | Where |
|---|---|---|
| Spring Security filter chain | Run | `config/SecurityConfig.java` |
| Stateless JWT (access + refresh, rotation, revocation) | Run | `security/TokenService.java`, `controller/AuthController.java` |
| OAuth2 resource server (`Bearer` tokens) | Run | `SecurityConfig.oauth2ResourceServer` |
| OIDC with Keycloak/Auth0 | Doc | See "OIDC swap" below |
| Cookie/session login, session fixation protection, max 1 session | Run | `controller/SessionController.java`, `SecurityConfig` |
| API key auth (service to service, constant-time compare) | Run | `security/ApiKeyAuthenticationFilter.java` |
| TOTP MFA (RFC 6238) | Run | `security/TotpService.java`, `controller/AuthController.java` |
| Login throttling + lockout that suspends the account | Run | `security/LoginAttemptService.java`, `service/AuthService.java` |
| RBAC (`hasRole`) | Run | `SecurityConfig`, `@PreAuthorize` rules |
| ABAC / ownership | Run | `@PostAuthorize` in `controller/MemberController.java` |
| Method security `@PreAuthorize`, `@PostAuthorize`, `@PostFilter` | Run | `controller/MemberController.java` |
| URL-pattern rules | Run | `SecurityConfig.authorizeHttpRequests` |
| Rate limiting (fixed window, shared counter) | Run | `security/RateLimitFilter.java`, `security/SharedRateLimiter.java` |
| CORS restriction | Run | `SecurityConfig.corsConfigurationSource` |
| CSRF for cookie flows only | Run | `SecurityConfig.isCsrfProtected` |
| Security headers (nosniff, DENY, HSTS, CSP, referrer, cache) | Run | `SecurityConfig.headers` |
| Request size limit | Run | `security/RequestSizeFilter.java`, `spring.servlet.multipart` |
| Bean Validation + custom rules | Run | `dto/*Request.java`, domain invariants |
| Correlation id logging | Run | `security/CorrelationIdFilter.java` |
| Distributed tracing (OTel, trace id in logs and errors) | Run | `micrometer-tracing-bridge-otel`, `CorrelationIdFilter`, `FilterSupport` |
| Distributed rate limit across instances | Run | `SharedRateLimiter` on the `SharedStateStore` (`jdbc` / `redis`) |
| Idempotency keys | Run | `security/IdempotencyFilter.java` |
| API versioning + deprecation | Run | `security/ApiVersionHeaderFilter.java`, `controller/MemberControllerV2.java` |

OIDC swap: set `spring.security.oauth2.resourceserver.jwt.issuer-uri` and replace
`TokenService.decoder()` with `JwtDecoders.fromIssuerLocation(...)`. Keep
`jwtAuthenticationConverter()` so Keycloak's `realm_access.roles` (or Auth0's
custom claim) maps to `ROLE_*`. Add a second chain with `.oauth2Login()` if the
browser needs the authorization-code flow.

Form login: the `/api/v1/session/login` controller exercises the same session,
fixation and CSRF guards as `formLogin()`; add `.formLogin()` only if a HTML login
page is wanted. HTTP Basic is enabled on the Actuator chain to show that pattern.

## 2. Data / persistence level

| Control | Status | Where |
|---|---|---|
| AES-256-GCM field encryption for PII | Run | `security/FieldEncryptor.java`, `PiiEncryptionConverter.java` |
| BCrypt password hashing (cost 12) | Run | `PasswordEncoder` bean |
| No secrets in JSON (`@JsonIgnore`, DTOs) | Run | `domain/Member.java`, `dto/MemberProfileResponse.java` |
| Data masking/redaction in responses and logs | Run | `security/Masking.java`, audit logs carry ids only |
| Parameterized queries only | Run | `repository/*.java` |
| Native SQL used safely with named params | Run | `MemberRepository.findErasableBefore` |
| Row-level security (production) | Doc/Config | `docs/sql/rls.sql` |
| Query-level ownership/tenant filtering | Run | `LoanService.loansOf`, `Authorized` checks in services |
| Audit trail (`@CreatedDate`, `@LastModifiedBy`) | Run | `domain/Member.java`, `config/AuditingConfig.java` |
| Hibernate Envers | Doc | Add `org.hibernate.orm:hibernate-envers` for full field history; current audit trail is application-level |
| Soft delete / GDPR retention | Run | `@SQLRestriction`, `Member.anonymizeForErasure` |
| Backup and restore | Doc | See below |

PostgreSQL RLS example (`docs/sql/rls.sql`):

```sql
ALTER TABLE members ENABLE ROW LEVEL SECURITY;
CREATE POLICY member_self ON members
  USING (username = current_setting('app.current_member', true));
```

Set `SET LOCAL app.current_member = 'alice'` per transaction from a Hibernate
`StatementInspector` or a transaction interceptor. The demo enforces the same
rule at query level, so it also works on H2.

Backup/restore: enable PITR on PostgreSQL (`pg_basebackup` + WAL archive), encrypt
backups with a KMS key, test restore quarterly, and keep erasure tombstones so a
restored dump cannot resurrect deleted PII.

## 3. Domain level

| Control | Status | Where |
|---|---|---|
| Encapsulation, no sensitive setters | Run | `domain/Member.java` |
| Borrowing and minor/guardian invariants | Run | `canBorrow`, `registerGuardian` |
| Money invariant (never negative, immutable) | Run | `domain/Money.java`, `Member.recordPayment` |
| Privacy by design: consent + erasure | Run | `recordConsent`, `anonymizeForErasure` |
| Data minimization in DTOs | Run | `dto/`, masked profile response |
| Domain events for security auditing | Run | `domain/MemberSecurityEvent.java` |
| Input sanitization at the boundary | Run | `domain/InputSanitizer.java` |
| PII classification enforced in code | Run | `@Pii` annotation on fields |

## 4. Transaction / concurrency level

| Control | Status | Where |
|---|---|---|
| SERIALIZABLE payment to prevent double spend | Run | `service/PaymentService.java` |
| Retry on serialization/concurrency failure | Run | `PaymentService.pay` |
| Optimistic locking (`@Version`) | Run | `domain/Member.java` |
| Pessimistic lock for last-copy checkout | Run | `BookCopyRepository.lockAvailableCopy` |
| Security check inside the mutation transaction (no TOCTOU) | Run | `LoanService.checkout` |
| Consistent lock ordering | Run | copy locked before loan insert |
| Database lock for multi-instance payments | Run | `payment/JdbcDistributedLock.java` (`payment_locks` table, expiry, owner release) |
| Distributed lock for checkout in a cluster | Doc | Use Redisson `RLock` or a Postgres advisory lock around checkout; local locks do not span processes |

## 5. Infrastructure / DevOps level

| Control | Status | Where |
|---|---|---|
| Secrets from environment/secrets manager | Config | `application.yml`, `.env.example` |
| No hardcoded credentials in the repo | Config | all defaults are labelled dev-only and overridable |
| TLS everywhere | Config | `server.ssl.*` snippet below; terminate at the gateway in compose |
| mTLS internal services | Doc | Configure client certs on the gateway/mesh; JWT + API key authenticate the app layer |
| Dependency scanning | Config | `./gradlew dependencyCheckAnalyze` (OWASP plugin), Dependabot, `mvn`/Gradle Snyk |
| SAST | Config | SpotBugs + FindSecBugs, SonarQube; commands below |
| DAST | Doc | OWASP ZAP baseline against the running service |
| Non-root, read-only container | Config | `Dockerfile`, `docker-compose.yml` |
| Image scanning | Doc | Trivy/Grype in CI: `trivy image obsidian-secure-shield:local` |
| No secrets in logs | Run | `AuditService` logs ids only; logging pattern includes correlation id |
| WAF / API gateway | Doc | Put the app behind an API gateway that re-checks JWT, rate limits and bot rules |
| Zero trust / service mesh | Doc | Istio/Spring Cloud Gateway; app still enforces its own authz |
| Secure Actuator | Run | separate chain: health and health probes public, metrics/Prometheus and the rest need ADMIN + HTTP Basic |
| Vault integration | Doc | `spring.cloud.vault` + `spring.config.import=vault://...`, or inject env vars from AWS Secrets Manager |

TLS snippet:

```yaml
server:
  ssl:
    enabled: true
    key-store: classpath:keystore.p12
    key-store-password: ${TLS_KEYSTORE_PASSWORD}
    key-store-type: PKCS12
    enabled-protocols: TLSv1.3,TLSv1.2
```

Security scanning commands (not part of the default build so it stays fast):

```bash
# OWASP dependency check (add plugin id 'org.owasp.dependencycheck' version '10.0.3')
./gradlew dependencyCheckAnalyze

# SpotBugs + FindSecBugs (add plugin 'com.github.spotbugs' and the findsecbugs plugin dependency)
./gradlew spotbugsMain

# OWASP ZAP baseline while the app runs
docker run --rm -t ghcr.io/zaproxy/zaproxy:stable zap-baseline.py \
  -t http://host.docker.internal:8080 -r zap-report.html
```

## 6. Compliance

| Control | Status | Where |
|---|---|---|
| OWASP API Top 10 mapping | Doc | `docs/OWASP-API-TOP10.md` |
| GDPR/CCPA export, consent, erasure | Run | `controller/ComplianceController.java` |
| Retention policy | Run/Config | soft delete + `findErasableBefore`; schedule a purge job |
| PCI-DSS scope reduction | Run | Card numbers and CVV never accepted (`security/CardDataGuard`); only an encrypted provider token is stored. See `docs/PAYMENT-SECURITY.md` |

## 7. Payment security

Full detail: [PAYMENT-SECURITY.md](PAYMENT-SECURITY.md).

| Control | Status | Where |
|---|---|---|
| Card data never accepted (Luhn + `tok_` pattern) | Run | `security/CardDataGuard.java`, `dto/TokenizeCardRequest.java` |
| Provider token encrypted at rest (AES-GCM) | Run | `domain/PaymentMethod.java`, `security/PiiEncryptionConverter.java` |
| Provider boundary with timeout and Bearer key | Run | `payment/PaymentProvider.java`, `HttpPaymentProvider.java` |
| Mock provider for demo and tests | Run | `payment/MockPaymentProvider.java` |
| Idempotent charge (unique key, replay first result) | Run | `service/CardPaymentService.charge` |
| Single writer per member across instances | Run | `payment/JdbcDistributedLock.java` |
| 3-D Secure / SCA challenge and confirm | Run | `PaymentTransaction.requireAction`, `POST /payments/{id}/confirm` |
| Refund capped at captured amount, debt restored | Run | `service/CardPaymentService.refund`, `Member.reversePayment` |
| Automatic refund when settlement fails | Run | `CardPaymentService.settle` |
| Webhook HMAC signature, timestamp tolerance, constant-time compare | Run | `security/WebhookSignatureVerifier.java` |
| Webhook replay guard (durable event id) | Run | `domain/WebhookEvent.java`, `PaymentWebhookService.handle` |
| Ledger vs provider reconciliation | Run | `CardPaymentService.reconcile`, `GET /api/v1/admin/payments/reconciliation` |
| Payment audit trail | Run | `service/AuditService.java`, `PaymentTransaction` state changes |
| Provider network token / device fingerprinting | Doc | Enable the provider's network tokenization and risk rules in its dashboard |
| Chargeback and dispute workflow | Doc | Use the provider dispute API; the ledger keeps the provider reference for each charge |
| Payout and fee accounting | Doc | Provider settlement report plus the reconciliation endpoint |

## 8. Platform and delivery controls

| Control | Status | Where |
|---|---|---|
| Versioned schema, validated at startup | Run | `src/main/resources/db/migration`, `spring.jpa.hibernate.ddl-auto: validate` |
| PostgreSQL deployment profile | Run | `application-postgres.yml` |
| Shared state across instances (idempotency, revocation, login counters) | Run | `security/SharedStateStore`, JDBC and Redis implementations |
| Provider circuit breaker, retry and timeout | Run | `HttpPaymentProvider`, `resilience4j` block in `application.yml` |
| Durable security audit trail | Run | `domain/AuditEvent`, `repository/AuditEventRepository`, `V2__audit_events.sql` |
| Metrics and probes | Run | `/actuator/prometheus`, `/actuator/health/liveness`, `/actuator/health/readiness` |
| Architecture rules in the build | Run | `test/.../architecture/ArchitectureSpec.groovy` |
| API contract | Run | `docs/openapi.yaml` |
| CI: build, tests, SAST, secret scan, image scan | Run | `.github/workflows/ci.yml` |
| Namespace, probes, PDB, HPA, network policy | Run | `deploy/k8s/app.yaml` |
| Central logging / SIEM shipping | Doc | Ship the JSON-less audit line and `correlationId` MDC to your log platform |
| Gateway rate limit | Doc | Keep the gateway limit as well; it also protects the app from traffic it never sees |
| Trace backend | Doc | Set `SHIELD_OTLP_*` and send the spans to your observability platform |

## Demo credentials vs production

Never ship the `application.yml` defaults. Generate with `openssl rand -base64 48`
(JWT), `openssl rand -base64 32` (PII) and a random API key; store them in Vault
or the platform secret store. The app logs a warning when it uses the demo PII key.
