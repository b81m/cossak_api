package ru.Lyalin.CossakText.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import ru.Lyalin.CossakText.exceptions.BadRequestException;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

@Service
@Slf4j
public class ImageStorageService {
    private static final long MAX_IMAGE_PIXELS = 25_000_000L;

    private final Path storageDirectory;

    public ImageStorageService(@Value("${app.lyalin.image-storage-dir:uploads/cossak-images}") String storageDirectory) {
        this.storageDirectory = Path.of(storageDirectory).toAbsolutePath().normalize();
    }

    public String save(byte[] image, String extension) {
        try {
            Files.createDirectories(storageDirectory);
            String imageName = UUID.randomUUID() + normalizeExtension(extension);
            Files.write(resolveImagePath(imageName), image);
            return imageName;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save image", e);
        }
    }

    public String saveUntilCommit(byte[] image, String extension) {
        String imageName = save(image, extension);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    deleteQuietly(imageName);
                }
            }
        });
        return imageName;
    }

    public String validateImage(byte[] image, String message) {
        if (image == null || image.length == 0) {
            throw new BadRequestException(message);
        }
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(image))) {
            if (input != null) {
                var readers = ImageIO.getImageReaders(input);
                if (readers.hasNext()) {
                    ImageReader reader = readers.next();
                    try {
                        reader.setInput(input);
                        String format = reader.getFormatName();
                        if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_IMAGE_PIXELS) {
                            throw new BadRequestException(message + ": images must not exceed 25 megapixels");
                        }
                        if (reader.read(0) != null) {
                            return format.equalsIgnoreCase("JPEG") ? "jpg" : format.toLowerCase(Locale.ROOT);
                        }
                    } finally {
                        reader.dispose();
                    }
                }
            }
        } catch (IOException e) {
            throw new BadRequestException(message);
        }
        throw new BadRequestException(message);
    }

    public byte[] read(String imageName) {
        return read(imageName, null);
    }

    public byte[] read(String imageName, Integer maxBytes) {
        if (imageName == null) {
            return null;
        }
        try (InputStream input = Files.newInputStream(resolveImagePath(imageName))) {
            if (maxBytes == null) {
                return input.readAllBytes();
            }
            byte[] data = input.readNBytes(maxBytes + 1);
            if (data.length > maxBytes) {
                throw new BadRequestException("Image page exceeds the byte limit. Use a smaller page or /cossak/history");
            }
            return data;
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read image " + imageName, e);
        }
    }

    public void delete(String imageName) {
        if (!StringUtils.hasText(imageName)) {
            return;
        }

        try {
            Files.deleteIfExists(resolveImagePath(imageName));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete image " + imageName, e);
        }
    }

    public void deleteQuietly(String imageName) {
        try {
            delete(imageName);
        } catch (RuntimeException exception) {
            log.warn("Could not delete image {}", imageName, exception);
        }
    }

    private Path resolveImagePath(String imageName) {
        Path imagePath = storageDirectory.resolve(imageName).normalize();
        if (!imagePath.startsWith(storageDirectory)) {
            throw new IllegalArgumentException("Invalid image name");
        }
        return imagePath;
    }

    private String getExtension(String filename) {
        String extension = StringUtils.getFilenameExtension(filename);
        return extension == null ? "" : extension;
    }

    private String normalizeExtension(String extension) {
        if (!StringUtils.hasText(extension)) {
            return "";
        }
        String normalizedExtension = extension.toLowerCase(Locale.ROOT);
        return normalizedExtension.startsWith(".") ? normalizedExtension : "." + normalizedExtension;
    }
}
