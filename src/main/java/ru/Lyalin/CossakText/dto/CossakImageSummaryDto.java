package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.RecognitionStatus;

import java.time.LocalDate;

public record CossakImageSummaryDto(Long id, LocalDate creationDate, String textPreview,
                                    RecognitionStatus status) {
}
