package com.obsidiansecureshield.dto;

import jakarta.validation.constraints.NotBlank;

public record MfaActivateRequest(@NotBlank String totpCode) {
}
