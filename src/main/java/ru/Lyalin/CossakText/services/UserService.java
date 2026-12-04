package ru.Lyalin.CossakText.services;

import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import ru.Lyalin.CossakText.dto.RegistrationRequestDto;
import ru.Lyalin.CossakText.dto.UserResponseDto;
import ru.Lyalin.CossakText.entities.Institution;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.enums.Role;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.exceptions.ConflictException;
import ru.Lyalin.CossakText.repositories.InstitutionRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class UserService {
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final UserRepository userRepository;
    private final InstitutionRepository institutionRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public UserResponseDto saveUser(RegistrationRequestDto registrationInfo) {
        if (registrationInfo == null) {
            throw new BadRequestException("Registration data is required");
        }
        Role requestedRole = registrationInfo.role() == null ? Role.USER : registrationInfo.role();
        Institution institution = resolveInstitution(registrationInfo.institution(), requestedRole == Role.ADMIN);
        return createAndSaveUser(
                registrationInfo.username(),
                registrationInfo.email(),
                registrationInfo.password(),
                requestedRole,
                institution
        );
    }

    @Transactional
    public UserResponseDto createAndSaveUser(String rawUsername, String rawEmail, String rawPassword,
                                             Role role, Institution institution) {
        validateCredentials(rawUsername, rawEmail, rawPassword);
        String username = rawUsername.trim();
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        Role effectiveRole = role == null ? Role.USER : role;

        if (userRepository.existsByUsername(username)) {
            throw new BadRequestException("Username is already taken");
        }
        if (userRepository.existsByEmail(email)) {
            throw new BadRequestException("Email is already in use");
        }

        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(rawPassword));
        user.setRole(effectiveRole);
        user.setInstitution(institution);
        User savedUser = userRepository.save(user);
        return toResponseDto(savedUser);
    }

    @Transactional(readOnly = true)
    public UserResponseDto getCurrentUserProfile() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        User user = userRepository.findByUsername(username);
        if (user == null) {
            throw new BadRequestException("User not found");
        }
        return toResponseDto(user);
    }

    public static UserResponseDto toResponseDto(User user) {
        return new UserResponseDto(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getRole(),
                user.getInstitutionName()
        );
    }

    private Institution resolveInstitution(String rawInstitution, boolean requiredForAdmin) {
        if (!StringUtils.hasText(rawInstitution)) {
            if (requiredForAdmin) {
                throw new BadRequestException("Institution is required for admin registration");
            }
            return null;
        }
        String name = rawInstitution.trim();
        if (name.length() < 2 || name.length() > 150 || name.indexOf(0) >= 0) {
            throw new BadRequestException("Institution name must be between 2 and 150 characters");
        }
        var existingInstitution = institutionRepository.findByNameIgnoreCase(name);
        if (requiredForAdmin) {
            if (existingInstitution.isPresent()) {
                throw new ConflictException("Public admin registration requires a new institution");
            }
            return institutionRepository.save(new Institution(name));
        }
        return existingInstitution.orElseThrow(() -> new BadRequestException("Institution does not exist"));
    }

    private void validateCredentials(String rawUsername, String rawEmail, String password) {
        if (rawUsername == null || rawUsername.isBlank()) {
            throw new BadRequestException("Username is required");
        }
        String trimmedUsername = rawUsername.trim();
        if (trimmedUsername.length() < 3 || trimmedUsername.length() > 50 || trimmedUsername.indexOf(0) >= 0) {
            throw new BadRequestException("Username must be between 3 and 50 characters");
        }
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new BadRequestException("Email is required");
        }
        String trimmedEmail = rawEmail.trim();
        if (trimmedEmail.length() > 255 || trimmedEmail.indexOf(0) >= 0 || !EMAIL_PATTERN.matcher(trimmedEmail).matches()) {
            throw new BadRequestException("Email must be a valid email address");
        }
        if (password == null || password.isBlank()) {
            throw new BadRequestException("Password is required");
        }
        if (password.indexOf(0) >= 0) {
            throw new BadRequestException("Password contains invalid characters");
        }
        if (password.length() < 7 || password.length() > 72
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadRequestException("Password must contain at least 7 characters and at most 72 UTF-8 bytes");
        }
        boolean hasUpper = password.codePoints().anyMatch(Character::isUpperCase);
        boolean hasLower = password.codePoints().anyMatch(Character::isLowerCase);
        boolean hasSpecial = password.codePoints()
                .anyMatch(cp -> !Character.isLetterOrDigit(cp) && !Character.isWhitespace(cp));
        if (!hasUpper || !hasLower || !hasSpecial) {
            throw new BadRequestException(
                    "Password must contain at least one uppercase letter, one lowercase letter, and one special character");
        }
    }
}
