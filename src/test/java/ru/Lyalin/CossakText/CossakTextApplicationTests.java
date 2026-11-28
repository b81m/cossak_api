package ru.Lyalin.CossakText;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.Lyalin.CossakText.dto.ApiResponseDto;
import ru.Lyalin.CossakText.exceptions.ExternalServiceException;
import ru.Lyalin.CossakText.services.CertificateTranslatorService;
import ru.Lyalin.CossakText.services.ImageStorageService;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false",
        "app.lyalin.recognition.poll-delay-ms=50",
        "jwt.secret=Y29zc2FrLXRlc3Qta2V5LXVzZWQtb25seS1mb3ItY29udGFpbmVy"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CossakTextApplicationTests {
    @TestConfiguration(proxyBeanMethods = false)
    static class DatabaseConfiguration {
        @Bean
        @ServiceConnection
        PostgreSQLContainer<?> postgres() {
            return new PostgreSQLContainer<>("postgres:15-alpine");
        }
    }

    @TempDir
    static Path imagesDirectory;

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ImageStorageService storage;

    @MockitoBean
    private CertificateTranslatorService translator;

    private byte[] scan;

    @DynamicPropertySource
    static void configureStorage(DynamicPropertyRegistry properties) {
        properties.add("app.lyalin.image-storage-dir", () -> imagesDirectory.toString());
    }

    @BeforeEach
    void prepareScan() throws IOException {
        try (ByteArrayOutputStream png = new ByteArrayOutputStream()) {
            ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", png);
            scan = png.toByteArray();
        }
    }

    @Test
    void historyIsPagedAndContainsOnlyTheCurrentUsersDocuments() throws Exception {
        String owner = registerAndLogin("history-owner");
        registerAndLogin("history-other");
        long first = insertDocument("history-owner", "First");
        long newest = insertDocument("history-owner", "Second");
        insertDocument("history-other", "Private");

        mvc.perform(get("/cossak/history").param("size", "1").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value((int) newest))
                .andExpect(jsonPath("$.items[0].originalImage").doesNotExist())
                .andExpect(jsonPath("$.items[0].status").value("DONE"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.hasNext").value(true));

        mvc.perform(get("/cossak/history").param("size", "1").param("page", "1")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value((int) first))
                .andExpect(jsonPath("$.hasNext").value(false));

        mvc.perform(get("/cossak/history").param("size", "101").header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isBadRequest());
    }

    @Test
    void correctedTranscriptIsSearchableAndDownloadsAsUtf8() throws Exception {
        String owner = registerAndLogin("text-owner");
        String stranger = registerAndLogin("text-other");
        long id = insertDocument("text-owner", "Original transcript");
        insertDocument("text-owner", "СУММА 50ab");

        mvc.perform(put("/cossak/{id}/transcript", id).header(HttpHeaders.AUTHORIZATION, stranger)
                        .contentType(MediaType.APPLICATION_JSON).content(transcriptBody("Foreign edit")))
                .andExpect(status().isNotFound());

        String correction = "Сумма 50%_";
        mvc.perform(put("/cossak/{id}/transcript", id).header(HttpHeaders.AUTHORIZATION, owner)
                        .contentType(MediaType.APPLICATION_JSON).content(transcriptBody(correction)))
                .andExpect(status().isNoContent());

        mvc.perform(get("/cossak/{id}", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalText").value("Original transcript"))
                .andExpect(jsonPath("$.text").value(correction));

        mvc.perform(get("/cossak/history").param("q", "СУММА 50%_")
                        .header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value((int) id));

        mvc.perform(get("/cossak/history").param("q", "Сумма").header(HttpHeaders.AUTHORIZATION, stranger))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());

        mvc.perform(get("/cossak/{id}/transcript", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(content().contentType("text/plain;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"transcript-" + id + ".txt\""))
                .andExpect(content().string(correction));
    }

    @Test
    void uploadReturnsWhileRecognitionIsBlockedAndFailedJobCanBeRetried() throws Exception {
        String owner = registerAndLogin("job-owner");
        String stranger = registerAndLogin("job-other");
        String longTranscript = "Recognized after retry. ".repeat(500);
        CountDownLatch recognitionStarted = new CountDownLatch(1);
        CountDownLatch releaseFirstAttempt = new CountDownLatch(1);
        when(translator.getTranscript(any(byte[].class))).thenAnswer(invocation -> {
            recognitionStarted.countDown();
            if (!releaseFirstAttempt.await(10, TimeUnit.SECONDS)) {
                throw new AssertionError("Upload request did not return while recognition was blocked");
            }
            throw new ExternalServiceException("Upstream is unavailable");
        }).thenAnswer(invocation -> {
            assertThat(invocation.<byte[]>getArgument(0)).isEqualTo(scan);
            return new ApiResponseDto(longTranscript, scan);
        });

        long id;
        try {
            id = upload(owner);
            assertThat(recognitionStarted.await(5, TimeUnit.SECONDS)).isTrue();
            assertStatus(id, owner, "PROCESSING");
            mvc.perform(get("/cossak/{id}/status", id).header(HttpHeaders.AUTHORIZATION, stranger))
                    .andExpect(status().isNotFound());
            mvc.perform(post("/cossak/{id}/retry", id).header(HttpHeaders.AUTHORIZATION, stranger))
                    .andExpect(status().isNotFound());
        } finally {
            releaseFirstAttempt.countDown();
        }

        awaitStatus(id, owner, "FAILED");
        mvc.perform(get("/cossak/{id}/status", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.errorMessage").value("Upstream is unavailable"));
        mvc.perform(post("/cossak/{id}/retry", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.errorMessage").doesNotExist());
        awaitStatus(id, owner, "DONE");

        mvc.perform(get("/cossak/{id}", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.translatedImage").isNotEmpty())
                .andExpect(jsonPath("$.text").value(longTranscript));

        mvc.perform(post("/cossak/{id}/retry", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isConflict());
    }

    @Test
    void schedulerRecoversExpiredClaimsAndLeavesFreshClaimsAlone() throws Exception {
        String owner = registerAndLogin("recovery-owner");
        when(translator.getTranscript(any(byte[].class))).thenReturn(new ApiResponseDto("Recovered", scan));
        long fresh = insertClaimedDocument("recovery-owner", 0);
        long expired = insertClaimedDocument("recovery-owner", 6);

        awaitStatus(expired, owner, "DONE");
        assertStatus(fresh, owner, "PROCESSING");
        mvc.perform(get("/cossak/{id}", expired).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value("Recovered"));
    }

    @Test
    void adminCanManageUsersAndViewImagesWithinOwnInstitution() throws Exception {
        String adminReg = json.writeValueAsString(Map.of(
                "username", "inst-admin",
                "email", "inst-admin@example.com",
                "password", "Password-for-tests",
                "role", "ADMIN",
                "institution", "Казачий архив"));
        mvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON).content(adminReg))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.institution").value("Казачий архив"));

        String loginResp = mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", "inst-admin", "password", "Password-for-tests"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.institution").value("Казачий архив"))
                .andReturn().getResponse().getContentAsString();
        String adminToken = "Bearer " + json.readTree(loginResp).get("token").asText();

        String staffPayload = json.writeValueAsString(Map.of(
                "username", "inst-staff",
                "email", "inst-staff@example.com",
                "password", "Password-for-tests"));
        mvc.perform(post("/admin/users").header(HttpHeaders.AUTHORIZATION, adminToken)
                        .contentType(MediaType.APPLICATION_JSON).content(staffPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.institution").value("Казачий архив"));

        String staffLoginResp = mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", "inst-staff", "password", "Password-for-tests"))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String staffToken = "Bearer " + json.readTree(staffLoginResp).get("token").asText();

        mvc.perform(get("/admin/users").header(HttpHeaders.AUTHORIZATION, staffToken))
                .andExpect(status().isForbidden());

        insertDocument("inst-staff", "Архивный документ");
        mvc.perform(get("/admin/users").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/admin/images").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].username").value("inst-staff"));
    }

    private String registerAndLogin(String username) throws Exception {
        String registration = json.writeValueAsString(Map.of(
                "username", username,
                "email", username + "@example.com",
                "password", "Password-for-tests"));
        String credentials = json.writeValueAsString(Map.of("username", username, "password", "Password-for-tests"));
        mvc.perform(post("/register").contentType(MediaType.APPLICATION_JSON).content(registration))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(username + "@example.com"));
        String response = mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON).content(credentials))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(response).get("token").asText();
    }

    private String transcriptBody(String text) throws IOException {
        return json.writeValueAsString(Map.of("text", text));
    }

    private long upload(String token) throws Exception {
        MockMultipartFile file = new MockMultipartFile("cossakImage", "synthetic.png", "image/png", scan);
        var response = mvc.perform(multipart("/cossak/add").file(file).header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse();
        long id = json.readTree(response.getContentAsString()).get("id").asLong();
        assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo("/cossak/" + id + "/status");
        return id;
    }

    private void awaitStatus(long id, String owner, String expected) {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertStatus(id, owner, expected));
    }

    private void assertStatus(long id, String owner, String expected) throws Exception {
        mvc.perform(get("/cossak/{id}/status", id).header(HttpHeaders.AUTHORIZATION, owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value(expected));
    }

    private long insertDocument(String username, String transcript) {
        return jdbc.queryForObject("""
                INSERT INTO cossak_images (user_id, text, creation_date)
                VALUES ((SELECT id FROM users WHERE username = ?), ?, CURRENT_DATE)
                RETURNING id
                """, Long.class, username, transcript);
    }

    private long insertClaimedDocument(String username, int minutesAgo) {
        return jdbc.queryForObject("""
                INSERT INTO cossak_images (user_id, original_image_name, file_type,
                    recognition_status, recognition_claim, recognition_started_at)
                VALUES ((SELECT id FROM users WHERE username = ?), ?, 'image/png',
                    'PROCESSING', ?, now() - make_interval(mins => ?))
                RETURNING id
                """, Long.class, username, storage.save(scan, "png"), UUID.randomUUID(), minutesAgo);
    }
}
