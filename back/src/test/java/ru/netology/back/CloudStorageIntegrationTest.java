package ru.netology.back;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import ru.netology.back.dto.ApiDtos.FileResponse;
import ru.netology.back.entity.AuthToken;
import ru.netology.back.entity.User;
import ru.netology.back.repository.AuthTokenRepository;
import ru.netology.back.repository.UserRepository;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CloudStorageIntegrationTest {
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");
    static final Path storage;

    static {
        try {
            storage = Files.createTempDirectory("cloud-storage-test");
        } catch (Exception ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("cloud.storage.root", storage::toString);
    }

    @Autowired
    TestRestTemplate rest;
    @Autowired
    UserRepository users;
    @Autowired
    AuthTokenRepository tokens;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    PasswordEncoder encoder;
    @LocalServerPort
    int port;

    @BeforeEach
    void ensureSecondUser() {
        if (users.findByLogin("alice@example.com").isEmpty()) {
            users.save(new User("alice@example.com", encoder.encode("secret")));
        }
        if (users.findByLogin("bob@example.com").isEmpty()) {
            users.save(new User("bob@example.com", encoder.encode("secret")));
        }
    }

    @Test
    void httpFlowProtectsUsersAndSupportsFileLifecycle() {
        ResponseEntity<String> failedLogin = rest.postForEntity("/login", login("user@gmail.com", "wrong"), String.class);
        assertThat(failedLogin.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(json(failedLogin.getBody()).path("message").asText()).isEqualTo("Неверный логин или пароль");
        assertThat(json(failedLogin.getBody()).path("id").asInt()).isEqualTo(400);
        assertThat(json(failedLogin.getBody()).path("email").isArray()).isTrue();
        assertThat(json(failedLogin.getBody()).path("password").isArray()).isTrue();
        assertThat(rest.getForEntity("/list?limit=3", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        String aliceToken = token("alice@example.com", "secret");
        String bobToken = token("bob@example.com", "secret");
        assertThat(aliceToken).isNotBlank();
        assertThat(rest.exchange("/list?limit=3", HttpMethod.GET, authenticated(aliceToken), String.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        ResponseEntity<Void> upload = rest.exchange("/file?filename=hello.txt", HttpMethod.POST,
                multipart(aliceToken, "hello.txt", "hello cloud"), Void.class);
        assertThat(upload.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rest.exchange("/file?filename=hello.txt", HttpMethod.POST,
                multipart(aliceToken, "hello.txt", "duplicate"), String.class).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<FileResponse[]> list = rest.exchange("/list?limit=3", HttpMethod.GET, authenticated(aliceToken), FileResponse[].class);
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(list.getBody()).extracting(FileResponse::filename).contains("hello.txt");

        ResponseEntity<byte[]> download = rest.exchange("/file?filename=hello.txt", HttpMethod.GET, authenticated(aliceToken), byte[].class);
        assertThat(download.getBody()).isEqualTo("hello cloud".getBytes(StandardCharsets.UTF_8));
        assertThat(rest.exchange("/file?filename=hello.txt", HttpMethod.GET, authenticated(bobToken), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(rest.exchange("/file?filename=hello.txt", HttpMethod.PUT, json(aliceToken, "{\"filename\":\"renamed.txt\"}"), Void.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(rest.exchange("/file?filename=renamed.txt", HttpMethod.DELETE, authenticated(aliceToken), Void.class).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(rest.exchange("/file?filename=../evil", HttpMethod.GET, authenticated(aliceToken), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.exchange("/file", HttpMethod.GET, authenticated(aliceToken), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rest.exchange("/list?limit=0", HttpMethod.GET, authenticated(aliceToken), String.class).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(rest.exchange("/logout", HttpMethod.POST, authenticated(aliceToken), Void.class).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(rest.exchange("/list?limit=3", HttpMethod.GET, authenticated(aliceToken), String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rejectsExpiredAuthenticationToken() {
        User user = users.findByLogin("alice@example.com").orElseThrow();
        String expiredRawToken = "expired-token-for-integration-test";
        tokens.save(new AuthToken(sha256(expiredRawToken), user, Instant.now().minusSeconds(1)));

        assertThat(rest.exchange("/list?limit=3", HttpMethod.GET, authenticated(expiredRawToken), String.class).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private String token(String login, String password) {
        ResponseEntity<String> response = rest.postForEntity("/login", login(login, password), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        try {
            return objectMapper.readTree(response.getBody()).path("auth-token").asText();
        } catch (Exception ex) {
            throw new AssertionError("Login response was not valid JSON", ex);
        }
    }

    private com.fasterxml.jackson.databind.JsonNode json(String value) {
        try {
            return objectMapper.readTree(value);
        } catch (Exception ex) {
            throw new AssertionError("Response was not valid JSON", ex);
        }
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }
    }

    private static HttpEntity<String> login(String login, String password) {
        return new HttpEntity<>("{\"login\":\"" + login + "\",\"password\":\"" + password + "\"}", jsonHeaders());
    }

    private static HttpEntity<Void> authenticated(String token) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("auth-token", "Bearer " + token);
        return new HttpEntity<>(headers);
    }

    private static HttpEntity<String> json(String token, String body) {
        HttpHeaders headers = jsonHeaders();
        headers.set("auth-token", "Bearer " + token);
        return new HttpEntity<>(body, headers);
    }

    private static HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return headers;
    }

    private static HttpEntity<MultiValueMap<String, Object>> multipart(String token, String name, String value) {
        ByteArrayResource resource = new ByteArrayResource(value.getBytes(StandardCharsets.UTF_8)) {
            @Override
            public String getFilename() {
                return name;
            }
        };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", resource);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        headers.set("auth-token", "Bearer " + token);
        return new HttpEntity<>(body, headers);
    }
}
