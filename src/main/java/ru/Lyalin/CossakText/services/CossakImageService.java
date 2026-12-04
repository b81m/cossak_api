package ru.Lyalin.CossakText.services;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import ru.Lyalin.CossakText.dto.CossakImageDetailsDto;
import ru.Lyalin.CossakText.dto.CossakImageDto;
import ru.Lyalin.CossakText.dto.CossakImagePageDto;
import ru.Lyalin.CossakText.dto.CossakImageSummaryDto;
import ru.Lyalin.CossakText.dto.CossakRecognitionDto;
import ru.Lyalin.CossakText.dto.ImagePayload;
import ru.Lyalin.CossakText.entities.CossakImage;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.enums.RecognitionStatus;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.exceptions.ConflictException;
import ru.Lyalin.CossakText.exceptions.ResourceNotFoundException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CossakImageService implements ICossakImageService {
    private static final int TEXT_PREVIEW_LENGTH = 160;
    private static final int IMAGE_PAGE_MAX_BYTES = 40 * 1024 * 1024;
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("image/jpeg", "image/png");
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("jpg", "jpeg", "png");

    private final CossakImageRepository cossakImageRepository;
    private final UserRepository userRepository;
    private final ImageStorageService imageStorageService;

    private User getCurrentUser() {
        String username = SecurityContextHolder.getContext().getAuthentication().getName();
        return userRepository.findByUsername(username);
    }

    @Override
    public List<CossakImageDto> findImagePageWithBytes(Pageable pageable) {
        User currentUser = getCurrentUser();
        Slice<CossakImage> images = cossakImageRepository.findByUser_IdOrderByIdDesc(currentUser.getId(), pageable);
        List<CossakImageDto> results = new ArrayList<>(images.getNumberOfElements());
        int remainingBytes = IMAGE_PAGE_MAX_BYTES;
        for (CossakImage image : images) {
            byte[] original = imageStorageService.read(image.getOriginalImageName(), remainingBytes);
            remainingBytes -= original == null ? 0 : original.length;
            byte[] translated = imageStorageService.read(image.getTranslatedImageName(), remainingBytes);
            remainingBytes -= translated == null ? 0 : translated.length;
            results.add(toDtoWithImages(image, original, translated));
        }
        return results;
    }

    @Override
    public CossakImagePageDto findImageHistory(Pageable pageable, String query) {
        User currentUser = getCurrentUser();
        Slice<CossakImage> matches = StringUtils.hasText(query)
                ? cossakImageRepository.searchTranscripts(currentUser.getId(), transcriptSearchPattern(query), pageable)
                : cossakImageRepository.findByUser_IdOrderByIdDesc(currentUser.getId(), pageable);
        Slice<CossakImageSummaryDto> images = matches.map(this::toSummaryDto);
        return new CossakImagePageDto(images.getContent(), images.getNumber(), images.getSize(), images.hasNext());
    }

    public static String transcriptSearchPattern(String query) {
        return "%" + query.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    public static String previewTranscript(String text) {
        return text == null ? null : text.substring(0,
                text.offsetByCodePoints(0, Math.min(TEXT_PREVIEW_LENGTH, text.codePointCount(0, text.length()))));
    }

    private CossakImageSummaryDto toSummaryDto(CossakImage image) {
        return new CossakImageSummaryDto(
                image.getId(),
                image.getCreationDate(),
                previewTranscript(image.getCurrentTranscript()),
                image.getRecognitionStatus()
        );
    }

    private CossakImageDto toDtoWithImages(CossakImage cossakImage, byte[] original, byte[] translated) {
        return new CossakImageDto(
                cossakImage.getId(),
                original,
                cossakImage.getOriginalImageName(),
                translated,
                cossakImage.getTranslatedImageName(),
                cossakImage.getFileType(),
                cossakImage.getCurrentTranscript(),
                cossakImage.getCreationDate(),
                cossakImage.getRecognitionStatus()
        );
    }

    @Override
    public CossakImageDetailsDto findById(Long id) {
        return toDetailsDto(findOwnedImage(id));
    }

    @Override
    @Transactional
    public void updateTranscript(Long id, String text) {
        if (!StringUtils.hasText(text) || text.indexOf(0) >= 0) {
            throw new BadRequestException("Transcript must contain text and cannot contain null characters");
        }
        CossakImage image = lockOwnedImage(id);
        requireRecognitionDone(image);
        image.setCorrectedText(text);
    }

    @Override
    public String getTranscript(Long id) {
        CossakImage image = findOwnedImage(id);
        requireRecognitionDone(image);
        String transcript = image.getCurrentTranscript();
        return transcript == null ? "" : transcript;
    }

    @Override
    public ImagePayload getOriginalImage(Long id) {
        CossakImage image = findOwnedImage(id);
        byte[] data = imageStorageService.read(image.getOriginalImageName());
        if (data == null) {
            throw new ResourceNotFoundException("Original image not found");
        }
        return new ImagePayload(data, resolveMediaType(image.getOriginalImageName(), image.getFileType()));
    }

    @Override
    public ImagePayload getTranslatedImage(Long id) {
        CossakImage image = findOwnedImage(id);
        requireRecognitionDone(image);
        byte[] data = imageStorageService.read(image.getTranslatedImageName());
        if (data == null) {
            throw new ResourceNotFoundException("Translated image not found");
        }
        return new ImagePayload(data, resolveMediaType(image.getTranslatedImageName(), image.getFileType()));
    }

    private MediaType resolveMediaType(String filename, String fallbackType) {
        String ext = StringUtils.getFilenameExtension(filename);
        if ("png".equalsIgnoreCase(ext)) {
            return MediaType.IMAGE_PNG;
        }
        if ("jpg".equalsIgnoreCase(ext) || "jpeg".equalsIgnoreCase(ext)) {
            return MediaType.IMAGE_JPEG;
        }
        if (StringUtils.hasText(fallbackType)) {
            return MediaType.parseMediaType(fallbackType);
        }
        return MediaType.APPLICATION_OCTET_STREAM;
    }

    private CossakImage findOwnedImage(Long id) {
        User currentUser = getCurrentUser();
        return cossakImageRepository.findCossakByIdAndUserId(id, currentUser.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Cossak image not found"));
    }

    @Override
    public CossakRecognitionDto getRecognitionStatus(Long id) {
        return toRecognitionDto(findOwnedImage(id));
    }

    @Override
    @Transactional
    public CossakRecognitionDto retryRecognition(Long id) {
        CossakImage image = lockOwnedImage(id);
        if (image.getRecognitionStatus() == RecognitionStatus.DONE) {
            throw new ConflictException("Recognition already completed");
        }
        if (image.getRecognitionStatus() == RecognitionStatus.FAILED) {
            image.setRecognitionStatus(RecognitionStatus.PENDING);
            image.setRecognitionError(null);
        }
        return toRecognitionDto(image);
    }

    @Override
    @Transactional
    public int retryAllFailed() {
        return cossakImageRepository.retryAllFailedForUser(getCurrentUser().getId());
    }

    private CossakRecognitionDto toRecognitionDto(CossakImage image) {
        return new CossakRecognitionDto(image.getId(), image.getRecognitionStatus(), image.getRecognitionError());
    }

    private CossakImage lockOwnedImage(Long id) {
        return cossakImageRepository.lockOwnedById(id, getCurrentUser().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Cossak image not found"));
    }

    private void requireRecognitionDone(CossakImage image) {
        if (image.getRecognitionStatus() != RecognitionStatus.DONE) {
            throw new ConflictException("Recognition result is not available");
        }
    }

    private CossakImageDetailsDto toDetailsDto(CossakImage cossakImage) {
        return new CossakImageDetailsDto(
                cossakImage.getId(),
                imageStorageService.read(cossakImage.getOriginalImageName()),
                imageStorageService.read(cossakImage.getTranslatedImageName()),
                cossakImage.getFileType(),
                cossakImage.getCurrentTranscript(),
                cossakImage.getText(),
                cossakImage.getRecognitionStatus(),
                cossakImage.getRecognitionError()
        );
    }

    @Override
    @Transactional
    public void deleteCossakImageById(Long id) {
        CossakImage image = lockOwnedImage(id);
        String originalImageName = image.getOriginalImageName();
        String translatedImageName = image.getTranslatedImageName();
        cossakImageRepository.delete(image);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                imageStorageService.deleteQuietly(originalImageName);
                imageStorageService.deleteQuietly(translatedImageName);
            }
        });
    }

    @Override
    @Transactional
    public CossakRecognitionDto saveCossakImage(MultipartFile file) {
        String filenameExtension = validateUploadedImage(file);
        byte[] originalImage;
        try {
            originalImage = file.getBytes();
        } catch (IOException exception) {
            throw new UncheckedIOException("Could not read uploaded image", exception);
        }
        String extension = imageStorageService.validateImage(originalImage, "Uploaded file is not a valid image");
        String expectedContentType = filenameExtension.equals("png") ? "image/png" : "image/jpeg";
        if (!filenameExtension.equals(extension) || !expectedContentType.equals(file.getContentType())) {
            throw new BadRequestException("Image content does not match its filename extension and content type");
        }

        User currentUser = getCurrentUser();
        String originalImageName = imageStorageService.saveUntilCommit(originalImage, extension);
        CossakImage image = new CossakImage(originalImageName, null, file.getContentType(), null, LocalDate.now());
        image.setUser(currentUser);
        return toRecognitionDto(cossakImageRepository.save(image));
    }

    private String validateUploadedImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Image file is required");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType)) {
            throw new BadRequestException("Only JPEG and PNG images are supported");
        }

        String extension = StringUtils.getFilenameExtension(file.getOriginalFilename());
        String normalizedExtension = extension == null ? "" : extension.toLowerCase(Locale.ROOT);
        if (!ALLOWED_EXTENSIONS.contains(normalizedExtension)) {
            throw new BadRequestException("Image file must have jpg, jpeg or png extension");
        }
        return normalizedExtension.equals("jpeg") ? "jpg" : normalizedExtension;
    }
}
