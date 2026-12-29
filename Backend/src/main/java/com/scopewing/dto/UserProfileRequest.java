package com.scopewing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;

import java.math.BigDecimal;

public record UserProfileRequest(
        @NotBlank @Size(min = 2, max = 100) String fullName,
        @Size(max = 32) String phoneNumber,
        @Size(max = 100) String city,
        @Size(max = 100) String state,
        @Size(max = 500) String address,
        @Size(max = 100) String occupation,
        @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal preferredMaxPrice,
        @DecimalMin("0.01") @Digits(integer = 14, fraction = 2) BigDecimal preferredMinMarketCapCr,
        @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal preferredMaxPeRatio,
        @Min(0) @Max(9007199254740991L) Long preferredMinDailyVolume
) {
    public UserProfileRequest(
            String fullName, String phoneNumber, String city, String state, String address, String occupation
    ) {
        this(fullName, phoneNumber, city, state, address, occupation, null, null, null, null);
    }
}
