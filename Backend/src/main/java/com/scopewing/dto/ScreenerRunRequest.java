package com.scopewing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ScreenerRunRequest(
        @NotBlank @Size(max = 500) String query
) {}
