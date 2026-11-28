package ru.Lyalin.CossakText.dto;

import ru.Lyalin.CossakText.enums.RecognitionStatus;

public record CossakImageDetailsDto(Long id, byte[] originalImage, byte[] translatedImage, String fileType,
                                    String text, String originalText, RecognitionStatus status,
                                    String errorMessage) {
}
