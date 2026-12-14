package com.obsidiansecureshield.dto;

public record MemberSummaryResponse(
    String username,
    String fullName,
    String status,
    String maskedPhone,
    String outstandingFines,
    boolean suspended
) {
}
