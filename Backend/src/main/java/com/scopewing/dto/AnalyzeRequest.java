package com.scopewing.dto;

import com.scopewing.model.RiskTolerance;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record AnalyzeRequest(
        @NotBlank(message = "Company name or symbol is required.")
        @Size(min = 2, max = 100, message = "Query must be between 2 and 100 characters.")
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9 .&'()._-]*",
                message = "Company name or symbol contains unsupported characters.")
        String query,

        @Size(max = 21, message = "CIN must be at most 21 characters.")
        String cin,

        @Min(value = 18, message = "Age must be at least 18.")
        @Max(value = 100, message = "Age must be at most 100.")
        Integer age,

        RiskTolerance risk,

        @DecimalMin(value = "0.01", message = "Allocation amount must be greater than zero.")
        @Digits(integer = 12, fraction = 2, message = "Allocation amount must have at most 2 decimal places.")
        BigDecimal allocationAmount
) {}
