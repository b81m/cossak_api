package ru.Lyalin.CossakText.dto;

import org.springframework.http.MediaType;

public record ImagePayload(byte[] data, MediaType contentType) {
}
