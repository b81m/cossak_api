package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.RecognitionStatus;

import java.time.LocalDate;

public record AdminImageSummaryDto(Long id, Long userId, String username, LocalDate creationDate,
                                   String textPreview, RecognitionStatus status) {
}
