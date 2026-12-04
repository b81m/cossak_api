package ru.Lyalin.CossakText;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import ru.Lyalin.CossakText.dto.AdminImagePageDto;
import ru.Lyalin.CossakText.dto.AdminUserCreateDto;
import ru.Lyalin.CossakText.dto.UserResponseDto;
import ru.Lyalin.CossakText.entities.CossakImage;
import ru.Lyalin.CossakText.entities.Institution;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.enums.RecognitionStatus;
import ru.Lyalin.CossakText.enums.Role;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.exceptions.ResourceNotFoundException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;
import ru.Lyalin.CossakText.services.AdminService;
import ru.Lyalin.CossakText.services.UserService;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminServiceTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private CossakImageRepository cossakImageRepository;

    @Mock
    private UserService userService;

    private AdminService adminService;
    private Institution institution;
    private User admin;

    @BeforeEach
    void setUp() {
        adminService = new AdminService(userRepository, cossakImageRepository, userService);
        institution = new Institution("Архив Дона");
        institution.setId(5L);
        admin = new User();
        admin.setId(1L);
        admin.setUsername("arch-admin");
        admin.setEmail("admin@don.ru");
        admin.setRole(Role.ADMIN);
        admin.setInstitution(institution);
        when(userRepository.findByUsername("arch-admin")).thenReturn(admin);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("arch-admin", null));
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsOnlyUsersFromAdminsInstitutionAndCreatesUsersInSameInstitution() {
        User staff = new User();
        staff.setId(2L);
        staff.setUsername("staff-1");
        staff.setEmail("staff@don.ru");
        staff.setRole(Role.USER);
        staff.setInstitution(institution);
        when(userRepository.findByInstitution_IdOrderByIdAsc(5L)).thenReturn(List.of(admin, staff));

        List<UserResponseDto> users = adminService.getInstitutionUsers();
        assertThat(users).hasSize(2);
        assertThat(users).extracting(UserResponseDto::institution).containsOnly("Архив Дона");

        AdminUserCreateDto createDto = new AdminUserCreateDto("new-staff", "new@don.ru", "Strong-Pass1", null);
        adminService.createInstitutionUser(createDto);
        verify(userService).createAndSaveUser("new-staff", "new@don.ru", "Strong-Pass1", Role.USER, institution);
    }

    @Test
    void isolatesRoleUpdatesAndUnlinkToAdminsInstitution() {
        when(userRepository.findByIdAndInstitution_Id(99L, 5L)).thenReturn(Optional.empty());

        assertThatExceptionOfType(ResourceNotFoundException.class)
                .isThrownBy(() -> adminService.updateUserRole(99L, Role.ADMIN));
        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> adminService.updateUserRole(1L, Role.USER));

        User staff = new User();
        staff.setId(2L);
        staff.setRole(Role.ADMIN);
        staff.setInstitution(institution);
        when(userRepository.findByIdAndInstitution_Id(2L, 5L)).thenReturn(Optional.of(staff));

        adminService.unlinkUserFromInstitution(2L);
        assertThat(staff.getInstitution()).isNull();
        assertThat(staff.getRole()).isEqualTo(Role.USER);
    }

    @Test
    void listsImagesForAdminsInstitution() {
        User staff = new User();
        staff.setId(2L);
        staff.setUsername("staff-1");
        CossakImage doc = new CossakImage();
        doc.setId(33L);
        doc.setUser(staff);
        doc.setText("Текст приказа");
        doc.setCreationDate(LocalDate.of(2026, 11, 26));
        doc.setRecognitionStatus(RecognitionStatus.DONE);
        PageRequest page = PageRequest.of(0, 10);
        when(cossakImageRepository.findByUser_Institution_IdOrderByIdDesc(5L, page))
                .thenReturn(new SliceImpl<>(List.of(doc), page, false));

        AdminImagePageDto result = adminService.getInstitutionImages(page, null);
        assertThat(result.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(33L);
            assertThat(item.userId()).isEqualTo(2L);
            assertThat(item.username()).isEqualTo("staff-1");
            assertThat(item.textPreview()).isEqualTo("Текст приказа");
        });
    }
}
