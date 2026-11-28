package ru.Lyalin.CossakText.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.Lyalin.CossakText.dto.AdminImagePageDto;
import ru.Lyalin.CossakText.dto.AdminUserCreateDto;
import ru.Lyalin.CossakText.dto.UserResponseDto;
import ru.Lyalin.CossakText.dto.UserRoleUpdateDto;
import ru.Lyalin.CossakText.services.AdminService;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin")
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/users")
    public List<UserResponseDto> getInstitutionUsers() {
        return adminService.getInstitutionUsers();
    }

    @PostMapping("/users")
    public ResponseEntity<UserResponseDto> createInstitutionUser(@RequestBody AdminUserCreateDto request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(adminService.createInstitutionUser(request));
    }

    @PatchMapping("/users/{id}/role")
    public UserResponseDto updateUserRole(@PathVariable Long id, @RequestBody(required = false) UserRoleUpdateDto body) {
        return adminService.updateUserRole(id, body == null ? null : body.role());
    }

    @DeleteMapping("/users/{id}/institution")
    public ResponseEntity<Void> unlinkUserFromInstitution(@PathVariable Long id) {
        adminService.unlinkUserFromInstitution(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/images")
    public AdminImagePageDto getInstitutionImages(
            @RequestParam(defaultValue = "0") String page,
            @RequestParam(defaultValue = "20") String size,
            @RequestParam(name = "q", required = false) String query) {
        return adminService.getInstitutionImages(CossakImageController.parsePageRequest(page, size), query);
    }
}
