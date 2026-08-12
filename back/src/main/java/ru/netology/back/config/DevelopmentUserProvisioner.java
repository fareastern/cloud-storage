package ru.netology.back.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import ru.netology.back.entity.User;
import ru.netology.back.repository.UserRepository;

@Component
@Profile("dev")
public class DevelopmentUserProvisioner implements ApplicationRunner {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String login;
    private final String password;

    public DevelopmentUserProvisioner(UserRepository users, PasswordEncoder passwordEncoder,
                                      @Value("${demo.user.login}") String login,
                                      @Value("${demo.user.password}") String password) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.login = login;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (login.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Для профиля dev необходимо задать DEMO_USER_LOGIN и DEMO_USER_PASSWORD");
        }
        users.findByLogin(login).orElseGet(() -> users.save(new User(login, passwordEncoder.encode(password))));
    }
}
