package com.obsidiansecureshield.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CheckoutRequest(
    @NotBlank String memberUsername,
    @NotNull UUID copyId
) {
}
