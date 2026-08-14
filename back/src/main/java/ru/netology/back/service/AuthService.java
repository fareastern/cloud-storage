package ru.netology.back.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.netology.back.entity.AuthToken;
import ru.netology.back.entity.User;
import ru.netology.back.exception.ApiException;
import ru.netology.back.exception.InvalidCredentialsException;
import ru.netology.back.repository.AuthTokenRepository;
import ru.netology.back.repository.UserRepository;

@Service
public class AuthService {
    private final UserRepository users;
    private final AuthTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final Duration expiration;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository users, AuthTokenRepository tokens, PasswordEncoder passwordEncoder,
                       @Value("${cloud.token.expiration}") Duration expiration) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.expiration = expiration;
    }

    @Transactional
    public String login(String login, String password) {
        User user = users.findByLogin(login)
                .filter(found -> passwordEncoder.matches(password, found.getPasswordHash()))
                .orElseThrow(InvalidCredentialsException::new);
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new AuthToken(hash(token), user, Instant.now().plus(expiration)));
        return token;
    }

    @Transactional(readOnly = true)
    public User requireUser(String rawToken) {
        return tokens.findByTokenHash(hash(rawToken))
                .filter(token -> token.isActive(Instant.now()))
                .map(AuthToken::getUser)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Требуется авторизация"));
    }

    @Transactional
    public void logout(String rawToken) {
        AuthToken token = tokens.findByTokenHash(hash(rawToken))
                .filter(item -> item.isActive(Instant.now()))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Требуется авторизация"));
        token.revoke();
    }

    public static String extractRawToken(String header) {
        if (header == null || header.isBlank())
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Требуется авторизация");
        return header.startsWith("Bearer ") ? header.substring(7) : header;
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Хеширование недоступно", ex);
        }
    }
}
