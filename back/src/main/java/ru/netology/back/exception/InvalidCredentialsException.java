package ru.netology.back.exception;

import org.springframework.http.HttpStatus;

public class InvalidCredentialsException extends ApiException {
    public InvalidCredentialsException() {
        super(HttpStatus.BAD_REQUEST, "Неверный логин или пароль");
    }
}
