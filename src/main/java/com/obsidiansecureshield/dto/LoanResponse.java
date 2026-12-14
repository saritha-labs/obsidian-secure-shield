package com.obsidiansecureshield.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record LoanResponse(UUID id, String title, Instant borrowedAt, LocalDate dueAt, boolean returned) {
}
