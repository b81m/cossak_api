package ru.Lyalin.CossakText;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;
import ru.Lyalin.CossakText.repositories.UserRepository;
import ru.Lyalin.CossakText.services.CossakImageService;
import ru.Lyalin.CossakText.services.ImageStorageService;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CossakUploadValidationTests {
    @TempDir
    private Path storageDirectory;

    @Mock
    private CossakImageRepository images;

    @Mock
    private UserRepository users;

    private CossakImageService service;
    private byte[] png;

    @BeforeEach
    void setUp() throws IOException {
        service = new CossakImageService(images, users, new ImageStorageService(storageDirectory.toString()));
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", output);
            png = output.toByteArray();
        }
    }

    @Test
    void rejectsEmptyUpload() {
        assertRejected("empty.png", "image/png", new byte[0], "Image file is required");
    }

    @Test
    void rejectsTruncatedPng() {
        byte[] truncated = Arrays.copyOf(png, 16);
        assertRejected("broken.png", "image/png", truncated, "Uploaded file is not a valid image");
    }

    @Test
    void rejectsPngDisguisedAsJpeg() {
        assertRejected("fake.jpg", "image/jpeg", png, "Image content does not match");
    }

    @Test
    void rejectsAnIncorrectContentType() {
        assertRejected("scan.png", "image/jpeg", png, "Image content does not match");
    }

    private void assertRejected(String filename, String contentType, byte[] content, String message) {
        MockMultipartFile file = new MockMultipartFile("cossakImage", filename, contentType, content);

        assertThatExceptionOfType(BadRequestException.class)
                .isThrownBy(() -> service.saveCossakImage(file))
                .withMessageContaining(message);
        assertThat(storageDirectory).isEmptyDirectory();
        verifyNoInteractions(images, users);
    }
}
