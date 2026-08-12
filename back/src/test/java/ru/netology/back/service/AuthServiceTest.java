package ru.netology.back.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import ru.netology.back.entity.User;
import ru.netology.back.exception.ApiException;
import ru.netology.back.repository.AuthTokenRepository;
import ru.netology.back.repository.UserRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    @Mock
    UserRepository users;
    @Mock
    AuthTokenRepository tokens;

    @Test
    void createsOpaqueSessionForValidCredentials() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        when(users.findByLogin("alice")).thenReturn(Optional.of(new User("alice", encoder.encode("secret"))));
        AuthService service = new AuthService(users, tokens, encoder, Duration.ofHours(1));

        String token = service.login("alice", "secret");

        assertThat(token).isNotBlank();
        assertThat(token).doesNotContain("secret");
        verify(tokens).save(any());
    }

    @Test
    void rejectsInvalidCredentials() {
        AuthService service = new AuthService(users, tokens, new BCryptPasswordEncoder(), Duration.ofHours(1));

        assertThatThrownBy(() -> service.login("missing", "bad"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(tokens);
    }
}
