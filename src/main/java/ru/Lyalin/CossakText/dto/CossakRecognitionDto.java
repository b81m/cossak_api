package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.RecognitionStatus;

public record CossakRecognitionDto(Long id, RecognitionStatus status, String errorMessage) {
}
