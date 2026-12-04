package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.Role;

public record JwtDto(String token, Role role, String institution) {
    public JwtDto(String token) {
        this(token, null, null);
    }
}
