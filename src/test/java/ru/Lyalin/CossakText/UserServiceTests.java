package ru.Lyalin.CossakText;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import ru.Lyalin.CossakText.dto.RegistrationRequestDto;
import ru.Lyalin.CossakText.dto.UserResponseDto;
import ru.Lyalin.CossakText.entities.Institution;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.enums.Role;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.exceptions.ConflictException;
import ru.Lyalin.CossakText.repositories.InstitutionRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;
import ru.Lyalin.CossakText.services.UserService;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTests {

    private static final String VALID_PASSWORD = "Strong-Password1";

    @Mock
    private UserRepository userRepository;

    @Mock
    private InstitutionRepository institutionRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void rejectsTooShortUsername() {
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("ab", "user@example.com", VALID_PASSWORD)))
                .withMessageContaining("3 and 50");
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void rejectsTooShortPassword() {
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "user@example.com", "Abc!12")))
                .withMessageContaining("at least 7 characters");
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void rejectsPasswordLongerThan72Utf8Bytes() {
        String password = "Ab!" + String.valueOf((char) 0x044F).repeat(35);
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "user@example.com", password)))
                .withMessageContaining("72 UTF-8 bytes");
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void rejectsPasswordWithoutUppercaseLowercaseOrSpecialCharacter() {
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "user@example.com", "weak-password")))
                .withMessageContaining("uppercase");
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "user@example.com", "WEAK-PASSWORD")))
                .withMessageContaining("lowercase");
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "user@example.com", "WeakPassword1")))
                .withMessageContaining("special character");
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void rejectsMissingOrInvalidEmail() {
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", " ", VALID_PASSWORD)))
                .withMessageContaining("Email is required");
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "not-an-email", VALID_PASSWORD)))
                .withMessageContaining("valid email");
        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void rejectsDuplicateEmail() {
        when(userRepository.existsByUsername("valid-user")).thenReturn(false);
        when(userRepository.existsByEmail("user@example.com")).thenReturn(true);

        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto("valid-user", "User@Example.COM", VALID_PASSWORD)))
                .withMessageContaining("Email is already in use");
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void normalizesEmailAndSavesUser() {
        when(userRepository.existsByUsername("valid-user")).thenReturn(false);
        when(userRepository.existsByEmail("user@example.com")).thenReturn(false);
        when(passwordEncoder.encode(VALID_PASSWORD)).thenReturn("hashed");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(42L);
            return u;
        });

        UserResponseDto response = userService.saveUser(
                new RegistrationRequestDto(" valid-user ", " User@Example.COM ", VALID_PASSWORD));

        assertThat(response.id()).isEqualTo(42L);
        assertThat(response.username()).isEqualTo("valid-user");
        assertThat(response.email()).isEqualTo("user@example.com");
        assertThat(response.role()).isEqualTo(Role.USER);
        assertThat(response.institution()).isNull();
    }

    @Test
    void registersAdminWithNewInstitutionAndBlocksSecondAdminRegistrationForSameInstitution() {
        Institution museum = new Institution("Казачий музей");
        museum.setId(10L);
        when(institutionRepository.findByNameIgnoreCase("Казачий музей"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(museum));
        when(institutionRepository.save(any(Institution.class))).thenReturn(museum);
        when(userRepository.existsByUsername("museum-admin")).thenReturn(false);
        when(userRepository.existsByEmail("admin@museum.ru")).thenReturn(false);
        when(passwordEncoder.encode(VALID_PASSWORD)).thenReturn("hashed");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User u = invocation.getArgument(0);
            u.setId(100L);
            return u;
        });

        UserResponseDto created = userService.saveUser(new RegistrationRequestDto(
                "museum-admin", "admin@museum.ru", VALID_PASSWORD, Role.ADMIN, " Казачий музей "));

        assertThat(created.role()).isEqualTo(Role.ADMIN);
        assertThat(created.institution()).isEqualTo("Казачий музей");

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto(
                        "intruder", "intruder@museum.ru", VALID_PASSWORD, Role.ADMIN, "Казачий музей")))
                .withMessageContaining("requires a new institution");
    }

    @Test
    void rejectsAdminRegistrationWithoutInstitution() {
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> userService.saveUser(new RegistrationRequestDto(
                        "admin-no-org", "admin@example.com", VALID_PASSWORD, Role.ADMIN, " ")))
                .withMessageContaining("Institution is required");
        verifyNoInteractions(userRepository, passwordEncoder);
    }
}
