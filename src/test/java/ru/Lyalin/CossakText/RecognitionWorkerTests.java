package ru.Lyalin.CossakText;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import ru.Lyalin.CossakText.dto.ApiResponseDto;
import ru.Lyalin.CossakText.entities.CossakImage;
import ru.Lyalin.CossakText.enums.RecognitionStatus;
import ru.Lyalin.CossakText.exceptions.ExternalServiceException;
import ru.Lyalin.CossakText.repositories.CossakImageRepository;
import ru.Lyalin.CossakText.services.CertificateTranslatorService;
import ru.Lyalin.CossakText.services.ImageStorageService;
import ru.Lyalin.CossakText.services.RecognitionWorker;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecognitionWorkerTests {
    @Mock
    private CossakImageRepository images;

    @Mock
    private ImageStorageService storage;

    @Mock
    private CertificateTranslatorService translator;

    @Mock
    private PlatformTransactionManager transactionManager;

    @ParameterizedTest(name = "stale attempt (recognition threw an exception: {0})")
    @ValueSource(booleans = {false, true})
    void staleAttemptLeavesTheNewerClaimUntouched(boolean failed) {
        CossakImage pending = new CossakImage();
        pending.setId(12L);
        pending.setOriginalImageName("original.png");
        when(images.lockNextRecognition(any(Instant.class))).thenReturn(Optional.of(pending));
        byte[] scan = {1};
        when(storage.read("original.png")).thenReturn(scan);
        when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());

        CossakImage reclaimed = new CossakImage();
        reclaimed.setId(12L);
        UUID newClaim = reclaimed.startRecognition(Instant.now());
        when(images.lockById(12L)).thenReturn(Optional.of(reclaimed));
        if (failed) {
            when(translator.getTranscript(scan)).thenThrow(new ExternalServiceException("Timed out"));
        } else {
            byte[] translated = {2};
            when(translator.getTranscript(scan)).thenReturn(new ApiResponseDto("Outdated text", translated));
            when(storage.validateImage(translated, "Invalid recognition output")).thenReturn("png");
        }

        RecognitionWorker worker = new RecognitionWorker(images, storage, translator,
                new TransactionTemplate(transactionManager));
        worker.processNext();

        assertThat(pending.getRecognitionClaim()).isNotNull().isNotEqualTo(newClaim);
        assertThat(reclaimed.getRecognitionClaim()).isEqualTo(newClaim);
        assertThat(reclaimed.getRecognitionStatus()).isEqualTo(RecognitionStatus.PROCESSING);
        assertThat(reclaimed.getText()).isNull();
        assertThat(reclaimed.getTranslatedImageName()).isNull();
        verify(storage, never()).saveUntilCommit(any(), any());
    }

    @org.junit.jupiter.api.Test
    void storesExternalServiceErrorMessageWhenUpstreamIsUnavailable() {
        CossakImage pending = new CossakImage();
        pending.setId(15L);
        pending.setOriginalImageName("original.png");
        when(images.lockNextRecognition(any(Instant.class))).thenReturn(Optional.of(pending));
        when(images.lockById(15L)).thenReturn(Optional.of(pending));
        byte[] scan = {1};
        when(storage.read("original.png")).thenReturn(scan);
        when(transactionManager.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(translator.getTranscript(scan)).thenThrow(new ExternalServiceException("Сервис распознавания временно недоступен"));

        RecognitionWorker worker = new RecognitionWorker(images, storage, translator,
                new TransactionTemplate(transactionManager));
        worker.processNext();

        assertThat(pending.getRecognitionStatus()).isEqualTo(RecognitionStatus.FAILED);
        assertThat(pending.getRecognitionError()).isEqualTo("Сервис распознавания временно недоступен");
    }
}
