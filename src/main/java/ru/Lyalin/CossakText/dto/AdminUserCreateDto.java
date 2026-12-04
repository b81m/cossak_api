package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.Role;

public record AdminUserCreateDto(String username, String email, String password, Role role) {
}
