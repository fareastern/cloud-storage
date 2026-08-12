package ru.netology.back;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.netology.back.entity.User;
import ru.netology.back.repository.StoredFileRepository;
import ru.netology.back.repository.UserRepository;
import ru.netology.back.storage.FileStorage;

@Testcontainers(disabledWithoutDocker = true)
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class PersistenceRestartIntegrationTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");
    static final Path storageRoot;

    static {
        try {
            storageRoot = Files.createTempDirectory("cloud-storage-restart-test");
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("cloud.storage.root", storageRoot::toString);
    }

    @Autowired
    TestRestTemplate rest;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    UserRepository users;
    @Autowired
    StoredFileRepository files;
    @Autowired
    PasswordEncoder passwordEncoder;
    @Autowired
    FileStorage storage;

    @Test
    @Order(1)
    void persistsMetadataAndBinaryBeforeContextRestart() {
        users.save(new User("restart@example.com", passwordEncoder.encode("secret")));
        String token = login("restart@example.com", "secret");

        assertThat(rest.exchange("/file?filename=persistent.txt", HttpMethod.POST,
                multipart(token, "persistent.txt", "survives restart"), Void.class).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @Order(2)
    void servesPersistedMetadataAndBinaryAfterContextRestart() throws Exception {
        User user = users.findByLogin("restart@example.com").orElseThrow();
        var metadata = files.findByUserIdAndFilename(user.getId(), "persistent.txt").orElseThrow();

        Path binary = storage.resolve(user.getId(), metadata.getStorageKey());
        assertThat(Files.readString(binary)).isEqualTo("survives restart");

        String token = login("restart@example.com", "secret");
        ResponseEntity<byte[]> response = rest.exchange("/file?filename=persistent.txt", HttpMethod.GET, authenticated(token), byte[].class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEqualTo("survives restart".getBytes(StandardCharsets.UTF_8));
    }

    private String login(String login, String password) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<String> response = rest.postForEntity("/login",
                new HttpEntity<>("{\"login\":\"" + login + "\",\"password\":\"" + password + "\"}", headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        try {
            JsonNode body = objectMapper.readTree(response.getBody());
            return body.path("auth-token").asText();
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static HttpEntity<Void> authenticated(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("auth-token", "Bearer " + token);
        return new HttpEntity<>(headers);
    }

    private static HttpEntity<MultiValueMap<String, Object>> multipart(String token, String filename, String contents) {
        ByteArrayResource file = new ByteArrayResource(contents.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", file);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.set("auth-token", "Bearer " + token);
        return new HttpEntity<>(body, headers);
    }
}
