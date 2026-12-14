# OWASP API Security Top 10 (2023) mapping

| # | Risk | Control in this demo | Where |
|---|---|---|---|
| API1 | Broken Object Level Authorization (BOLA) | No path username where the object is the caller (`/compliance/me`), `@PostAuthorize` for `/{username}`, loan return checks the owner, staff-only list | `controller/MemberController.java`, `LoanService.returnCopy`, `ComplianceController` |
| API2 | Broken Authentication | Short-lived JWT + rotating refresh tokens + revocation, BCrypt-12, TOTP MFA, lockout + suspension, session fixation protection | `TokenService`, `AuthService`, `LoginAttemptService`, `SecurityConfig` |
| API3 | Broken Object Property Level Authorization | DTOs only, PII masked, passwordHash/mfaSecret `@JsonIgnore` and absent from DTOs | `dto/`, `domain/Member.java`, `Masking` |
| API4 | Unrestricted Resource Consumption | Per-client fixed window (429 + Retry-After), counted in the shared store, request body cap, TTL-bounded idempotency map, pagination-style limit on audit | `RateLimitFilter`, `SharedRateLimiter`, `RequestSizeFilter`, `IdempotencyFilter` |
| API5 | Broken Function Level Authorization | URL rules plus `@PreAuthorize`; service endpoint needs `ROLE_SERVICE`; v2/v1 both authenticated | `SecurityConfig`, `MemberController`, `ServiceController` |
| API6 | Unrestricted Access to Sensitive Business Flows | Durable idempotency keys on card payments, single-writer lock per member, 3-D Secure, lockout, serializable fine payment | `CardPaymentService`, `IdempotencyFilter`, `PaymentService` |
| API7 | Server Side Request Forgery | No endpoint takes a URL to fetch; outbound clients should use an allow-list if added | — |
| API8 | Security Misconfiguration | CSP, nosniff, DENY, HSTS, referrer policy, no-store, strict CORS, Actuator lockdown, generic 500s | `SecurityConfig`, `GlobalExceptionHandler` |
| API9 | Improper Inventory Management | Versioned paths, `Deprecation`/`Sunset`/`X-API-Version` headers, no undocumented admin routes | `ApiVersionHeaderFilter`, `MemberControllerV2` |
| API10 | Unsafe Consumption of Third-Party APIs | Every provider response is parsed to a typed result, the client has a 10s timeout, and a webhook is trusted only with a valid HMAC signature, a fresh timestamp and an unseen event id | `payment/HttpPaymentProvider`, `WebhookSignatureVerifier`, `PaymentWebhookService` |

## Quick threat notes

- **Token theft**: access tokens live 15 minutes; logout revokes the id on every
  request via a validator. The revoked set lives in `SharedStateStore`, so it is
  shared in a cluster (JDBC or Redis).
- **Enumeration**: login returns the same 401 for unknown user and wrong password
  (and counts both). Member lookup returns 404 only to authenticated staff/owner.
- **PII exit points**: only `/compliance/me/export` returns unmasked values, and only
  to the subject. Logs carry ids, never PII.
- **Concurrency**: checkout locks the copy; a payment runs SERIALIZABLE with retry
  and takes a database lock per member; the card charge is idempotent on the key.
- **Money**: card data stays at the provider; the ledger holds a token, an amount
  and a state that cannot move backwards.
- **Availability**: rate limiting is per API key/IP and counts every instance in
  the shared store; body size is capped; DB pool should be sized and timed out in
  production.
