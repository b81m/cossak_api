package ru.Lyalin.CossakText.controllers;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import ru.Lyalin.CossakText.dto.JwtDto;
import ru.Lyalin.CossakText.dto.LoginRequestDto;
import ru.Lyalin.CossakText.dto.RegistrationRequestDto;
import ru.Lyalin.CossakText.dto.UserResponseDto;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.services.JwtService;
import ru.Lyalin.CossakText.services.UserService;

@RestController
public class UserController {
    private final UserService userService;
    private final JwtService jwtService;
    private final AuthenticationManager authenticationManager;

    public UserController(UserService userService, JwtService jwtService, AuthenticationManager authenticationManager) {
        this.userService = userService;
        this.jwtService = jwtService;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/register")
    public UserResponseDto register(@RequestBody RegistrationRequestDto registrationInfo) {
        return userService.saveUser(registrationInfo);
    }

    @PostMapping("/login")
    public ResponseEntity<JwtDto> login(@RequestBody LoginRequestDto loginInfo) {
        validateLoginInfo(loginInfo);
        String username = loginInfo.username().trim();
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(username, loginInfo.password()));

        if (authentication.isAuthenticated()) {
            User principal = (User) authentication.getPrincipal();
            return ResponseEntity.status(HttpStatus.OK).body(
                    new JwtDto(jwtService.generateToken(username), principal.getRole(), principal.getInstitutionName()));
        }
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(null);
    }

    @GetMapping("/username")
    public String getUserName() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }

    @GetMapping("/me")
    public UserResponseDto getCurrentUser() {
        return userService.getCurrentUserProfile();
    }

    private void validateLoginInfo(LoginRequestDto loginInfo) {
        if (loginInfo == null || loginInfo.username() == null || loginInfo.username().isBlank()) {
            throw new BadRequestException("Username is required");
        }
        if (loginInfo.password() == null || loginInfo.password().isBlank()) {
            throw new BadRequestException("Password is required");
        }
    }
}
