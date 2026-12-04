package ru.Lyalin.CossakText.dto;

import java.util.List;

public record CossakImagePageDto(List<CossakImageSummaryDto> items, int page, int size, boolean hasNext) {
}
