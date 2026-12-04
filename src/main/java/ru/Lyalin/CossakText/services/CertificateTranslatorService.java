package ru.Lyalin.CossakText.services;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import ru.Lyalin.CossakText.dto.ApiResponseDto;
import ru.Lyalin.CossakText.exceptions.ExternalServiceException;

@Service
public class CertificateTranslatorService {
    private final String cossakApiUrl;
    private final String healthUrl;
    private final RestClient restClient;
    private final RestClient healthRestClient;

    public CertificateTranslatorService(@Value("${app.lyalin.cossak-api-url}") String cossakApiUrl,
                                        @Value("${app.lyalin.cossak-health-url:}") String healthUrl) {
        this.cossakApiUrl = cossakApiUrl;
        this.healthUrl = healthUrl;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(60000);
        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .build();

        SimpleClientHttpRequestFactory healthFactory = new SimpleClientHttpRequestFactory();
        healthFactory.setConnectTimeout(2000);
        healthFactory.setReadTimeout(2000);
        this.healthRestClient = RestClient.builder()
                .requestFactory(healthFactory)
                .build();
    }

    public ApiResponseDto getTranscript(byte[] originalImage) {
        try {
            ApiResponseDto response = restClient.post()
                    .uri(cossakApiUrl)
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .body(originalImage)
                    .retrieve()
                    .body(ApiResponseDto.class);

            if (response == null || response.transcribedImage() == null) {
                throw new ExternalServiceException("Сервис распознавания вернул некорректный ответ");
            }
            return response;
        } catch (ResourceAccessException e) {
            throw new ExternalServiceException("Сервис распознавания временно недоступен");
        } catch (RestClientResponseException e) {
            throw new ExternalServiceException("Внешний сервис распознавания вернул ошибку: HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            throw new ExternalServiceException("Ошибка при обращении к сервису распознавания");
        }
    }

    public boolean isServiceAvailable() {
        boolean hasHealthEndpoint = !healthUrl.isBlank();
        try {
            return healthRestClient.get()
                    .uri(hasHealthEndpoint ? healthUrl : cossakApiUrl)
                    .retrieve()
                    .toBodilessEntity()
                    .getStatusCode().is2xxSuccessful();
        } catch (RestClientResponseException e) {
            // The recognition route accepts POST. A GET can only confirm that the route is present.
            return !hasHealthEndpoint && e.getStatusCode().value() == 405;
        } catch (RestClientException | IllegalArgumentException e) {
            return false;
        }
    }
}
