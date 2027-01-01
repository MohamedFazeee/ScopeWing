package com.scopewing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SavedScreenRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 500) String queryText
) {}
