package ru.netology.back.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotBlank;

import java.util.List;

public final class ApiDtos {
    private ApiDtos() {
    }

    public record LoginRequest(@NotBlank String login, @NotBlank String password) {
    }

    public record LoginResponse(String authToken) {
        @JsonCreator
        public LoginResponse(@JsonProperty("auth-token") String authToken) {
            this.authToken = authToken;
        }

        @Override
        @JsonProperty("auth-token")
        public String authToken() {
            return authToken;
        }
    }

    public record RenameRequest(String name, String filename) {
        public String requestedName() {
            return name != null ? name : filename;
        }
    }

    public record FileResponse(String filename, long size, long editedAt) {
    }

    public record ErrorResponse(String message, int id) {
    }

    public record LoginErrorResponse(String message, int id, List<String> email, List<String> password) {
    }
}
