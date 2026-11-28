package ru.Lyalin.CossakText.controllers;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import lombok.RequiredArgsConstructor;
import ru.Lyalin.CossakText.dto.CossakImageDetailsDto;
import ru.Lyalin.CossakText.dto.CossakImageDto;
import ru.Lyalin.CossakText.dto.CossakImagePageDto;
import ru.Lyalin.CossakText.dto.CossakTranscriptUpdateDto;
import ru.Lyalin.CossakText.dto.CossakRecognitionDto;
import ru.Lyalin.CossakText.dto.ImagePayload;
import ru.Lyalin.CossakText.exceptions.BadRequestException;
import ru.Lyalin.CossakText.services.CertificateTranslatorService;
import ru.Lyalin.CossakText.services.CossakImageService;

@RestController
@RequiredArgsConstructor
@RequestMapping("/cossak")
public class CossakImageController {

    private final CossakImageService cossakImageService;
    private final CertificateTranslatorService translatorService;

    @GetMapping("/all")
    public ResponseEntity<List<CossakImageDto>> getAllCossakImages(
            @RequestParam(defaultValue = "0") String page,
            @RequestParam(defaultValue = "5") String size) {
        PageRequest pageable = parsePageRequest(page, size);
        if (pageable.getPageSize() > 5) {
            throw new BadRequestException("Image page size must be between 1 and 5");
        }
        List<CossakImageDto> cossakImages = cossakImageService.findImagePageWithBytes(pageable);
        return ResponseEntity.status(HttpStatus.OK).body(cossakImages);
    }

    @GetMapping("/history")
    public CossakImagePageDto getImageHistory(
            @RequestParam(defaultValue = "0") String page,
            @RequestParam(defaultValue = "20") String size,
            @RequestParam(name = "q", required = false) String query) {
        return cossakImageService.findImageHistory(parsePageRequest(page, size), query);
    }

    static PageRequest parsePageRequest(String page, String size) {
        int pageNumber;
        int pageSize;
        try {
            pageNumber = Integer.parseInt(page);
            pageSize = Integer.parseInt(size);
        } catch (NumberFormatException e) {
            throw new BadRequestException("Page and size must be integers");
        }

        if (pageNumber < 0 || pageSize < 1 || pageSize > 100
                || (long) pageNumber * pageSize > Integer.MAX_VALUE) {
            throw new BadRequestException("Invalid page or size. Page must be non-negative and size must be between 1 and 100");
        }

        return PageRequest.of(pageNumber, pageSize);
    }

    @GetMapping("/{id}")
    public ResponseEntity<CossakImageDetailsDto> getCossakImageById(@PathVariable Long id) {
        CossakImageDetailsDto cossakImage = cossakImageService.findById(id);
        return ResponseEntity.status(HttpStatus.OK).body(cossakImage);
    }

    @GetMapping("/{id}/original")
    public ResponseEntity<byte[]> downloadOriginalImage(@PathVariable Long id) {
        ImagePayload payload = cossakImageService.getOriginalImage(id);
        return ResponseEntity.ok()
                .contentType(payload.contentType())
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(payload.data());
    }

    @GetMapping("/{id}/translated")
    public ResponseEntity<byte[]> downloadTranslatedImage(@PathVariable Long id) {
        ImagePayload payload = cossakImageService.getTranslatedImage(id);
        return ResponseEntity.ok()
                .contentType(payload.contentType())
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePrivate())
                .body(payload.data());
    }

    @PutMapping("/{id}/transcript")
    public ResponseEntity<Void> updateTranscript(@PathVariable Long id,
                                                 @RequestBody(required = false) CossakTranscriptUpdateDto update) {
        cossakImageService.updateTranscript(id, update == null ? null : update.text());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/transcript")
    public ResponseEntity<byte[]> downloadTranscript(@PathVariable Long id) {
        byte[] text = cossakImageService.getTranscript(id).getBytes(StandardCharsets.UTF_8);
        ContentDisposition attachment = ContentDisposition.attachment()
                .filename("transcript-" + id + ".txt")
                .build();
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString())
                .body(text);
    }

    @PostMapping("/add")
    public ResponseEntity<CossakRecognitionDto> createCossakImage(@RequestParam MultipartFile cossakImage) {
        CossakRecognitionDto recognition = cossakImageService.saveCossakImage(cossakImage);
        return ResponseEntity.accepted().location(URI.create("/cossak/" + recognition.id() + "/status")).body(recognition);
    }

    @GetMapping("/{id}/status")
    public CossakRecognitionDto getRecognitionStatus(@PathVariable Long id) {
        return cossakImageService.getRecognitionStatus(id);
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<CossakRecognitionDto> retryRecognition(@PathVariable Long id) {
        return ResponseEntity.accepted().body(cossakImageService.retryRecognition(id));
    }

    @PostMapping("/retry-failed")
    public ResponseEntity<Map<String, Integer>> retryAllFailed() {
        return ResponseEntity.accepted().body(Map.of("requeued", cossakImageService.retryAllFailed()));
    }

    @GetMapping("/service-status")
    public ResponseEntity<Map<String, Boolean>> getRecognitionServiceStatus() {
        return ResponseEntity.ok(Map.of("available", translatorService.isServiceAvailable()));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteCossakImageById(@PathVariable Long id) {
        cossakImageService.deleteCossakImageById(id);
        return ResponseEntity.status(HttpStatus.OK).body("Successfully deleted");
    }
}
