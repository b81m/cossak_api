package ru.Lyalin.CossakText.services;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import ru.Lyalin.CossakText.dto.AdminImagePageDto;
import ru.Lyalin.CossakText.dto.AdminImageSummaryDto;
import ru.Lyalin.CossakText.dto.AdminUserCreateDto;
import ru.Lyalin.CossakText.dto.UserResponseDto;
import ru.Lyalin.CossakText.entities.CossakImage;
import ru.Lyalin.CossakText.entities.Institution;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.enums.Role;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.exceptions.ResourceNotFoundException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserRepository userRepository;
    private final CossakImageRepository cossakImageRepository;
    private final UserService userService;

    private User requireCurrentAdminWithInstitution() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        User admin = userRepository.findByUsername(username);
        if (admin == null || admin.getInstitution() == null) {
            throw new BadRequestException("Admin must be linked to an institution");
        }
        return admin;
    }

    @Transactional(readOnly = true)
    public List<UserResponseDto> getInstitutionUsers() {
        Institution institution = requireCurrentAdminWithInstitution().getInstitution();
        return userRepository.findByInstitution_IdOrderByIdAsc(institution.getId()).stream()
                .map(UserService::toResponseDto)
                .toList();
    }

    @Transactional
    public UserResponseDto createInstitutionUser(AdminUserCreateDto request) {
        if (request == null) {
            throw new BadRequestException("User data is required");
        }
        Institution institution = requireCurrentAdminWithInstitution().getInstitution();
        return userService.createAndSaveUser(
                request.username(),
                request.email(),
                request.password(),
                request.role() == null ? Role.USER : request.role(),
                institution
        );
    }

    @Transactional
    public UserResponseDto updateUserRole(Long userId, Role role) {
        if (role == null) {
            throw new BadRequestException("Role is required");
        }
        User admin = requireCurrentAdminWithInstitution();
        if (admin.getId().equals(userId) && role != Role.ADMIN) {
            throw new BadRequestException("Admin cannot downgrade their own role");
        }
        User target = userRepository.findByIdAndInstitution_Id(userId, admin.getInstitution().getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found in your institution"));
        target.setRole(role);
        return UserService.toResponseDto(target);
    }

    @Transactional
    public void unlinkUserFromInstitution(Long userId) {
        User admin = requireCurrentAdminWithInstitution();
        if (admin.getId().equals(userId)) {
            throw new BadRequestException("Admin cannot unlink themselves from the institution");
        }
        User target = userRepository.findByIdAndInstitution_Id(userId, admin.getInstitution().getId())
                .orElseThrow(() -> new ResourceNotFoundException("User not found in your institution"));
        target.setInstitution(null);
        target.setRole(Role.USER);
    }

    @Transactional(readOnly = true)
    public AdminImagePageDto getInstitutionImages(Pageable pageable, String query) {
        Long institutionId = requireCurrentAdminWithInstitution().getInstitution().getId();
        Slice<CossakImage> matches = StringUtils.hasText(query)
                ? cossakImageRepository.searchInstitutionTranscripts(
                        institutionId, CossakImageService.transcriptSearchPattern(query), pageable)
                : cossakImageRepository.findByUser_Institution_IdOrderByIdDesc(institutionId, pageable);
        Slice<AdminImageSummaryDto> page = matches.map(image -> new AdminImageSummaryDto(
                image.getId(),
                image.getUser().getId(),
                image.getUser().getUsername(),
                image.getCreationDate(),
                CossakImageService.previewTranscript(image.getCurrentTranscript()),
                image.getRecognitionStatus()
        ));
        return new AdminImagePageDto(page.getContent(), page.getNumber(), page.getSize(), page.hasNext());
    }
}
