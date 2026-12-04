package ru.Lyalin.CossakText.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import ru.Lyalin.CossakText.dto.ApiResponseDto;
import ru.Lyalin.CossakText.enums.RecognitionStatus;
import ru.Lyalin.CossakText.exceptions.ExternalServiceException;
import ru.Lyalin.CossakText.exceptions.ResourceNotFoundException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class RecognitionWorker {
    private static final Duration CLAIM_TIMEOUT = Duration.ofMinutes(5);

    private final CossakImageRepository imageRepository;
    private final ImageStorageService imageStorage;
    private final CertificateTranslatorService translator;
    private final TransactionTemplate transactions;

    @Scheduled(fixedDelayString = "${app.lyalin.recognition.poll-delay-ms:2000}")
    public void processNext() {
        Instant now = Instant.now();
        Job job = transactions.execute(transaction -> imageRepository.lockNextRecognition(now.minus(CLAIM_TIMEOUT))
                .map(image -> new Job(image.getId(), image.getOriginalImageName(), image.startRecognition(now)))
                .orElse(null));
        if (job == null) {
            return;
        }

        try {
            byte[] scan = imageStorage.read(job.originalImageName());
            if (scan == null) {
                throw new ResourceNotFoundException("Оригинал изображения не найден");
            }
            ApiResponseDto result = translator.getTranscript(scan);
            String extension = imageStorage.validateImage(result.transcribedImage(), "Invalid recognition output");

            transactions.executeWithoutResult(transaction -> imageRepository.lockById(job.id())
                    .filter(image -> job.claim().equals(image.getRecognitionClaim()))
                    .ifPresent(image -> {
                        String filename = imageStorage.saveUntilCommit(result.transcribedImage(), extension);
                        image.setTranslatedImageName(filename);
                        image.setText(result.transcript());
                        image.finishRecognition(RecognitionStatus.DONE);
                    }));
        } catch (ExternalServiceException | ResourceNotFoundException exception) {
            log.warn("Recognition failed for document {}: {}", job.id(), exception.getMessage());
            transactions.executeWithoutResult(transaction -> imageRepository.lockById(job.id())
                    .filter(image -> job.claim().equals(image.getRecognitionClaim()))
                    .ifPresent(image -> image.finishRecognition(RecognitionStatus.FAILED, exception.getMessage())));
        } catch (RuntimeException exception) {
            log.warn("Recognition failed for document {}", job.id(), exception);
            transactions.executeWithoutResult(transaction -> imageRepository.lockById(job.id())
                    .filter(image -> job.claim().equals(image.getRecognitionClaim()))
                    .ifPresent(image -> image.finishRecognition(RecognitionStatus.FAILED, "Ошибка обработки результата распознавания")));
        }
    }

    private record Job(Long id, String originalImageName, UUID claim) {
    }
}
