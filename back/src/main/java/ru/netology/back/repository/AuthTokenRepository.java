package ru.netology.back.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.netology.back.entity.AuthToken;

public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {
    Optional<AuthToken> findByTokenHash(String tokenHash);
}
