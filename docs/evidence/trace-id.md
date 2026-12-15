---
title: Trace Id Log Capture
---

# Trace Id Log Capture

The log pattern is `[correlationId] [traceId]`. These two lines came from a
successful login and a refused login in the same run.

```text
2026-12-14 14:31:04.964 INFO  [demo-trace]  [6b5fcdcf130d25e3f17f58d68eadbcba] c.o.service.AuditService - security audit event
2026-12-14 14:31:54.169 INFO  [demo-denied] [29c1d7828bc5cf884e8b2e0818a95574] c.o.service.AuditService - security audit event
```

The second request sent a wrong password and got `401`. Both events are in the
audit trail. The correlation id ties each log line to the request that caused it.
The same trace id goes to an OTLP collector when `SHIELD_OTLP_ENABLED=true`.
