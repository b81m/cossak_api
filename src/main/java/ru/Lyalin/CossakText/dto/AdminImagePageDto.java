package ru.Lyalin.CossakText.dto;

import java.util.List;

public record AdminImagePageDto(List<AdminImageSummaryDto> items, int page, int size, boolean hasNext) {
}
