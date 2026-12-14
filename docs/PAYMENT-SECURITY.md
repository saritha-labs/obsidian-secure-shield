# Payment security

This service records and settles library fines. It does **not** hold card data.
All card capture, 3-D Secure and settlement happen at the payment provider, so
the service stays outside PCI-DSS card-data scope (SAQ A style). It keeps only a
provider token, the card brand and the last four digits.

## Scope and data

| Data | Stored here? | Where |
|---|---|---|
| Card number (PAN) | No — rejected by `CardDataGuard` | never |
| CVV / full expiry track | No | never |
| Provider token | Yes, AES-256-GCM encrypted at rest | `payment_methods.token` |
| Brand + last 4 | Yes, display only | `payment_methods` |
| Provider id (charge / refund) | Yes | `payment_transactions`, `payment_refunds` |
| Amount, currency, status | Yes | payment ledger |
| Webhook secret, provider key | Environment or secret store only | `SHIELD_PAYMENTS_*` |

## Controls

1. **Token only.** `TokenizeCardRequest` accepts `tok_...` and `CardDataGuard`
   rejects any 13-19 digit value with a valid Luhn check digit. A PAN in the body
   is a `400`, and it never reaches a log line.
2. **Provider boundary.** `payment/PaymentProvider` is the only path to money.
   `MockPaymentProvider` runs the demo offline; `HttpPaymentProvider` calls the
   real provider with a 10s timeout and a Bearer key.
3. **Idempotency.** `POST /api/v1/payments` needs `Idempotency-Key`. A unique
   column on the ledger makes the insert the guard, so a retry returns the first
   payment and cannot charge twice, even with several instances.
4. **Authorisation.** The payment endpoints use the member's own identity; a
   member cannot read or confirm another member's payment (404, not 403, to avoid
   enumeration). Refunds need `LIBRARIAN` or `ADMIN`.
5. **3-D Secure / SCA.** A charge above `shield.payments.sca-threshold` returns
   `REQUIRES_ACTION` and a challenge URL. The payment settles only after a valid
   challenge; a failed challenge is recorded as `DECLINED`.
6. **Single writer.** `JdbcDistributedLock` takes a row-level lock on
   `payment:<member>` with an expiry, so two instances cannot pay for one member
   at the same time, and a crash cannot block the member forever.
7. **Refunds.** A refund is its own row, capped at the refundable amount, and it
   restores the fine debt with the same serializable transaction used for a
   payment. Over-refunds and refunds of uncaptured payments are refused.
8. **Webhooks.** `POST /api/v1/payments/webhook` is public, so the HMAC-SHA256
   signature over `timestamp.body` is the authentication. The check uses a
   constant-time compare and a 5-minute tolerance, so a replayed request fails.
   The event id is a primary key, so a duplicate delivery is applied once.
9. **Compensation.** If the card is captured but the fine cannot be settled, the
   charge is refunded at once and the ledger row is marked `REFUNDED` with the
   reason `settlement_failed`.
10. **Reconciliation.** `GET /api/v1/admin/payments/reconciliation?from=&to=`
    compares the ledger (`CAPTURED`, `PARTIALLY_REFUNDED`, `REFUNDED`) with the
    provider settlement report and lists missing references and totals.
11. **Audit.** Every capture, refund, card-method change and webhook is written to
    the audit trail with ids and amounts, never with a token or PII.

## State machine

```
PENDING ──capture──> CAPTURED ──refund(all)──> REFUNDED
   │                    └──────refund(part)──> PARTIALLY_REFUNDED
   ├──requireAction──> REQUIRES_ACTION ──capture──> CAPTURED
   ├──decline───────> DECLINED
   └──fail──────────> FAILED
CAPTURED ──settlement failure──> REFUNDED (automatic reversal)
```

A captured payment can never be declined and a refunded payment can never fail;
`PaymentTransaction` throws on an invalid transition.

## Configuration

| Key | Default | Meaning |
|---|---|---|
| `shield.payments.provider` | `mock` | `mock` or `http` |
| `shield.payments.base-url` | `https://payments.example.test` | provider API base |
| `shield.payments.api-key` | dev-only value | provider key, from env |
| `shield.payments.webhook-secret` | dev-only value | HMAC secret, at least 16 chars |
| `shield.payments.webhook-tolerance-seconds` | `300` | max timestamp skew |
| `shield.payments.sca-threshold` | `50.00` | amount above which SCA is required |
| `shield.payments.lock-ttl-seconds` | `10` | lock expiry |

## Operations

- Set real values for `SHIELD_PAYMENTS_API_KEY` and
  `SHIELD_PAYMENTS_WEBHOOK_SECRET` before any deployment. The app refuses a
  webhook secret shorter than 16 characters at startup.
- Run reconciliation daily and alert on `balanced=false`.
- A row stuck in `REQUIRES_ACTION` has no money movement; let it expire and let
  the member start a new payment with a new idempotency key.
- Keep the provider dashboard as the source of truth for disputes; this ledger is
  the application-side record.
- Backups must be encrypted and must not resurrect a deleted member. The ledger
  stores no card data, so a dump is lower risk than a card database.
