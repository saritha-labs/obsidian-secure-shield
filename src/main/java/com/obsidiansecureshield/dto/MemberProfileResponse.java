package com.obsidiansecureshield.dto;

/**
 * Response DTO for member data. PII is masked and passwordHash/mfaSecret are
 * not part of the DTO at all — data minimization by construction.
 */
public record MemberProfileResponse(
    String username,
    String fullName,
    String maskedGovernmentId,
    String maskedPhone,
    String status,
    String outstandingFines,
    boolean minor,
    boolean mfaEnabled,
    String guardianName
) {
}
