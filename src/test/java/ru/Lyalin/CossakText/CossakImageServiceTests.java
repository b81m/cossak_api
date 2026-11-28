package ru.Lyalin.CossakText;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.SliceImpl;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import ru.Lyalin.CossakText.dto.CossakImagePageDto;
import ru.Lyalin.CossakText.dto.ImagePayload;
import ru.Lyalin.CossakText.entities.CossakImage;
import ru.Lyalin.CossakText.entities.User;
import ru.Lyalin.CossakText.enums.RecognitionStatus;
import ru.Lyalin.CossakText.exceptions.ConflictException;
import ru.Lyalin.CossakText.exceptions.ResourceNotFoundException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;
import ru.Lyalin.CossakText.services.CossakImageService;
import ru.Lyalin.CossakText.services.ImageStorageService;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CossakImageServiceTests {
    @Mock
    private CossakImageRepository images;
    @Mock
    private UserRepository users;
    @Mock
    private ImageStorageService storage;

    private CossakImageService service;

    @BeforeEach
    void setUp() {
        service = new CossakImageService(images, users, storage);
        User owner = new User();
        owner.setId(7L);
        when(users.findByUsername("owner")).thenReturn(owner);
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("owner", null));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsAUnicodeSafePreviewWithoutReadingImages() {
        CossakImage document = new CossakImage();
        document.setId(12L);
        document.setText("Original");
        document.setCorrectedText("a".repeat(159) + "😀" + "trailing text");
        document.setRecognitionStatus(RecognitionStatus.DONE);
        PageRequest page = PageRequest.of(1, 2);
        when(images.findByUser_IdOrderByIdDesc(7L, page))
                .thenReturn(new SliceImpl<>(List.of(document), page, true));

        CossakImagePageDto history = service.findImageHistory(page, null);

        assertThat(history.page()).isEqualTo(1);
        assertThat(history.size()).isEqualTo(2);
        assertThat(history.hasNext()).isTrue();
        assertThat(history.items()).singleElement().satisfies(item -> {
            assertThat(item.id()).isEqualTo(12L);
            assertThat(item.textPreview()).isEqualTo("a".repeat(159) + "😀");
            assertThat(item.status()).isEqualTo(RecognitionStatus.DONE);
        });
        verifyNoInteractions(storage);
    }

    @Test
    void statusLookupUsesTheCurrentOwner() {
        when(images.findCossakByIdAndUserId(12L, 7L)).thenReturn(Optional.empty());

        assertThatExceptionOfType(ResourceNotFoundException.class)
                .isThrownBy(() -> service.getRecognitionStatus(12L));
        verifyNoInteractions(storage);
    }

    @Test
    void cannotEditOrDownloadWhileRecognitionIsPending() {
        CossakImage document = new CossakImage();
        when(images.lockOwnedById(12L, 7L)).thenReturn(Optional.of(document));
        when(images.findCossakByIdAndUserId(12L, 7L)).thenReturn(Optional.of(document));

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> service.updateTranscript(12L, "Updated text"));
        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> service.getTranscript(12L));
        assertThat(document.getCorrectedText()).isNull();
    }

    @Test
    void returnsBinaryOriginalAndTranslatedImagesWithMediaType() {
        CossakImage document = new CossakImage();
        document.setId(12L);
        document.setOriginalImageName("orig.png");
        document.setTranslatedImageName("trans.jpg");
        document.setRecognitionStatus(RecognitionStatus.DONE);
        byte[] origBytes = {1, 2, 3};
        byte[] transBytes = {4, 5, 6};
        when(images.findCossakByIdAndUserId(12L, 7L)).thenReturn(Optional.of(document));
        when(storage.read("orig.png")).thenReturn(origBytes);
        when(storage.read("trans.jpg")).thenReturn(transBytes);

        ImagePayload original = service.getOriginalImage(12L);
        ImagePayload translated = service.getTranslatedImage(12L);

        assertThat(original.data()).isEqualTo(origBytes);
        assertThat(original.contentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(translated.data()).isEqualTo(transBytes);
        assertThat(translated.contentType()).isEqualTo(MediaType.IMAGE_JPEG);
    }
}
