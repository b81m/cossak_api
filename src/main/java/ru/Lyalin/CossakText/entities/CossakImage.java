package ru.Lyalin.CossakText.entities;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import ru.Lyalin.CossakText.enums.RecognitionStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "cossak_images")
public class CossakImage {
    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true)
    private String originalImageName;

    @Column(unique = true)
    private String translatedImageName;

    private String fileType;

    @Column(columnDefinition = "text")
    private String text;

    @Column(name = "corrected_text")
    private String correctedText;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RecognitionStatus recognitionStatus = RecognitionStatus.PENDING;

    private UUID recognitionClaim;
    private Instant recognitionStartedAt;

    @Column(name = "recognition_error", length = 500)
    private String recognitionError;

    private LocalDate creationDate;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    public UUID startRecognition(Instant startedAt) {
        recognitionStatus = RecognitionStatus.PROCESSING;
        recognitionClaim = UUID.randomUUID();
        recognitionStartedAt = startedAt;
        recognitionError = null;
        return recognitionClaim;
    }

    public void finishRecognition(RecognitionStatus status) {
        finishRecognition(status, null);
    }

    public void finishRecognition(RecognitionStatus status, String errorMessage) {
        recognitionStatus = status;
        recognitionClaim = null;
        recognitionStartedAt = null;
        if (status == RecognitionStatus.DONE) {
            recognitionError = null;
        } else if (errorMessage != null) {
            recognitionError = errorMessage.length() > MAX_ERROR_LENGTH
                    ? errorMessage.substring(0, MAX_ERROR_LENGTH)
                    : errorMessage;
        }
    }

    public String getCurrentTranscript() {
        return correctedText == null ? text : correctedText;
    }

    public CossakImage(String originalImageName, String translatedImageName, String fileType, String text, LocalDate creationDate) {
        this.originalImageName = originalImageName;
        this.translatedImageName = translatedImageName;
        this.fileType = fileType;
        this.text = text;
        this.creationDate = creationDate;
    }
}
