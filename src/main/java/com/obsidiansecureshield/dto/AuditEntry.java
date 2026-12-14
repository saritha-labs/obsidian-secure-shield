package com.obsidiansecureshield.dto;

import java.time.Instant;

public record AuditEntry(Instant at, String correlationId, String actor, String action, String target) {
}
