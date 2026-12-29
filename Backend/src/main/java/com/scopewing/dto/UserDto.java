package com.scopewing.dto;

import com.scopewing.model.UserAccount;

import java.math.BigDecimal;

public record UserDto(
        String fullName,
        String email,
        String phoneNumber,
        String city,
        String state,
        String address,
        String occupation,
        BigDecimal preferredMaxPrice,
        BigDecimal preferredMinMarketCapCr,
        BigDecimal preferredMaxPeRatio,
        Long preferredMinDailyVolume
) {
    public static UserDto from(UserAccount user) {
        return new UserDto(user.getFullName(), user.getEmail(), user.getPhoneNumber(),
                user.getCity(), user.getState(), user.getAddress(), user.getOccupation(),
                user.getPreferredMaxPrice(), user.getPreferredMinMarketCapCr(),
                user.getPreferredMaxPeRatio(), user.getPreferredMinDailyVolume());
    }
}
