package com.scopewing.dto;

import com.scopewing.model.UserAccount;

public record UserDto(
        String fullName,
        String email,
        String phoneNumber,
        String city,
        String state,
        String address,
        String occupation
) {
    public static UserDto from(UserAccount user) {
        return new UserDto(user.getFullName(), user.getEmail(), user.getPhoneNumber(),
                user.getCity(), user.getState(), user.getAddress(), user.getOccupation());
    }
}
