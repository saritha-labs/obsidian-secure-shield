package com.obsidiansecureshield.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public record CreateMemberRequest(
    @NotBlank @Pattern(regexp = "[a-z0-9._-]{3,64}") String username,
    @NotBlank @Size(min = 12, max = 128) String password,
    @NotBlank @Size(max = 120) String fullName,
    @NotNull @Past LocalDate dateOfBirth,
    @NotBlank @Size(max = 40) String governmentIdNumber,
    @NotBlank @Size(max = 32) String primaryPhone,
    @Size(max = 120) String guardianName,
    @Size(max = 32) String guardianPhone
) {
}
