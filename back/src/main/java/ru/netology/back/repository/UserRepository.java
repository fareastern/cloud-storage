package ru.netology.back.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.netology.back.entity.User;

public interface UserRepository extends JpaRepository<User, Long> {
    Optional<User> findByLogin(String login);
}
