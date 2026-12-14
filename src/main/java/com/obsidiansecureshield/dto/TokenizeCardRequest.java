package com.obsidiansecureshield.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * Only the provider token is accepted. A card number, CVV or expiry in the body
 * is a validation error, so the service never receives card data.
 */
public record TokenizeCardRequest(
    @NotBlank(message = "A provider token is required")
    @Pattern(regexp = "^tok_[A-Za-z0-9_\\-]{4,116}$", message = "The provider token must start with tok_")
    String providerToken,
    @NotBlank(message = "A card brand is required")
    @Pattern(regexp = "^[A-Za-z][A-Za-z ]{1,19}$", message = "Use a simple card brand name")
    String brand,
    @NotBlank(message = "The last four digits are required")
    @Pattern(regexp = "^[0-9]{4}$", message = "The last four digits must be numeric")
    String last4,
    @Min(value = 1, message = "Expiry month must be 1-12")
    @Max(value = 12, message = "Expiry month must be 1-12")
    int expMonth,
    @Min(value = 2024, message = "Expiry year is out of range")
    @Max(value = 2100, message = "Expiry year is out of range")
    int expYear
) {
}
