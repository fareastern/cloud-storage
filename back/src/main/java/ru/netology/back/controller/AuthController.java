package ru.netology.back.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import ru.netology.back.dto.ApiDtos.LoginRequest;
import ru.netology.back.dto.ApiDtos.LoginResponse;
import ru.netology.back.service.AuthService;

@RestController
public class AuthController {
    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return new LoginResponse(authService.login(request.login(), request.password()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestHeader("auth-token") String token) {
        authService.logout(AuthService.extractRawToken(token));
        return ResponseEntity.ok().build();
    }
}
