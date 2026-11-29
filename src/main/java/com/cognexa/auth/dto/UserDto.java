package com.cognexa.auth.dto;

import com.cognexa.dataaccess.entity.UserEntity;

import java.util.UUID;

public record UserDto(UUID id, String username, String email, String role) {
    public static UserDto from(UserEntity user) {
        return new UserDto(user.getId(), user.getUsername(), user.getEmail(), user.getGlobalRole());
    }
}
