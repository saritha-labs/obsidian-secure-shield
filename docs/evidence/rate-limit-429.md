---
title: Rate Limit 429 Capture
---

# Rate Limit 429 Capture

A live burst against a small budget (`SHIELD_RATE_LIMIT_CAPACITY=3`,
`SHIELD_RATE_LIMIT_REFILL=1`). The fourth request is rejected with `429` and a
`Retry-After` header. The body is RFC 7807 JSON with the correlation id and the
trace id.

```text
=== request 1 ===
HTTP/1.1 401
X-Correlation-Id: demo-429
X-RateLimit-Remaining: 2

=== request 2 ===
HTTP/1.1 401
X-Correlation-Id: demo-429
X-RateLimit-Remaining: 1

=== request 3 ===
HTTP/1.1 401
X-Correlation-Id: demo-429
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
