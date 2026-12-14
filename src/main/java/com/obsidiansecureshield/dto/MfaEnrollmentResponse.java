package com.obsidiansecureshield.dto;

public record MfaEnrollmentResponse(String secret, String otpauthUri) {
}
