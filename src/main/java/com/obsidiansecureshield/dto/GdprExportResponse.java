package com.obsidiansecureshield.dto;

import java.time.LocalDate;

/**
 * Subject access request export. This is the only place where unmasked PII is
 * returned, and it requires the subject's own token (or ADMIN).
 */
public record GdprExportResponse(
    String username,
    String fullName,
    LocalDate dateOfBirth,
    String governmentIdNumber,
    String primaryPhone,
    String accessibilityNotes,
    String guardianName,
    String guardianPhone,
    boolean marketingConsent,
    boolean analyticsConsent,
    String outstandingFines,
    String exportedAt
) {
}
