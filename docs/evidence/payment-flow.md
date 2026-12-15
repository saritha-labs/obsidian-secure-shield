---
title: Payment Flow Capture
---

# Payment Flow Capture

A full card payment run on a live instance. The SCA threshold was lowered to
`1.00`, so the `4.00` charge triggers 3-D Secure.

```text
===== 1. Login as alice (MEMBER) =====
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9...", "tokenType": "Bearer", "expiresInSeconds": 900 }

===== 2. Login as admin (ADMIN, for the refund step) =====
{ "accessToken": "eyJhbGciOiJIUzI1NiJ9...", "tokenType": "Bearer", "expiresInSeconds": 900 }

===== 3. Tokenize a card: a provider token only, never a PAN =====
{ "id": "38bc6d31-fcf9-4e92-af06-19ab9fc5aea8", "brand": "Visa", "last4": "4242", "expired": false }

===== 4. Charge 4.00 USD (above the SCA threshold of 1.00) -> REQUIRES_ACTION =====
{ "transactionId": "36dd9e01-79bd-4b8c-afb4-ae46244a5df9", "status": "REQUIRES_ACTION", "amount": "4.00", "currency": "USD", "requiresAction": true }

===== 5. Idempotent replay with the same key -> same payment, no second charge =====
{ "transactionId": "36dd9e01-79bd-4b8c-afb4-ae46244a5df9", "status": "REQUIRES_ACTION", "amount": "4.00" }

===== 6. Complete the 3-D Secure challenge -> CAPTURED =====
{ "transactionId": "36dd9e01-79bd-4b8c-afb4-ae46244a5df9", "status": "CAPTURED", "amount": "4.00" }

===== 7. Refund by admin (capped at the captured amount) =====
{ "refundId": "494b7a35-e5ea-4684-8bab-b675489ade36", "status": "SUCCEEDED", "amount": "4.00" }

===== 8. Card data in the body is rejected (CardDataGuard) =====
{ "title": "Bad Request", "status": 400, "fieldErrors": { "providerToken": "The provider token must start with tok_" } }

Flow complete.
```

The full raw capture is in the repository at `docs/evidence/payment-flow.txt`.
