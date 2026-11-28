package ru.Lyalin.CossakText.services;

import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;
import ru.Lyalin.CossakText.dto.CossakImageDetailsDto;
import ru.Lyalin.CossakText.dto.CossakImageDto;
import ru.Lyalin.CossakText.dto.CossakImagePageDto;
import ru.Lyalin.CossakText.dto.CossakRecognitionDto;
import ru.Lyalin.CossakText.dto.ImagePayload;

import java.util.List;

public interface ICossakImageService {
    CossakImageDetailsDto findById(Long id);

    void deleteCossakImageById(Long id);

    CossakRecognitionDto saveCossakImage(MultipartFile file);

    CossakRecognitionDto getRecognitionStatus(Long id);

    CossakRecognitionDto retryRecognition(Long id);

    int retryAllFailed();

    List<CossakImageDto> findImagePageWithBytes(Pageable pageable);

    CossakImagePageDto findImageHistory(Pageable pageable, String query);

    void updateTranscript(Long id, String text);

    String getTranscript(Long id);

    ImagePayload getOriginalImage(Long id);

    ImagePayload getTranslatedImage(Long id);
}
