package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.Role;

public record RegistrationRequestDto(String username, String email, String password, Role role, String institution) {
    public RegistrationRequestDto(String username, String email, String password) {
        this(username, email, password, null, null);
    }
}
