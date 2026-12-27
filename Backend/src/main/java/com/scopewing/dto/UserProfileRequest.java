package com.scopewing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UserProfileRequest(
        @NotBlank @Size(min = 2, max = 100) String fullName,
        @Size(max = 32) String phoneNumber,
        @Size(max = 100) String city,
        @Size(max = 100) String state,
        @Size(max = 500) String address,
        @Size(max = 100) String occupation
) {}
