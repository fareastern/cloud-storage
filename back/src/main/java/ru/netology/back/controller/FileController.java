package ru.netology.back.controller;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import ru.netology.back.dto.ApiDtos.FileResponse;
import ru.netology.back.dto.ApiDtos.RenameRequest;
import ru.netology.back.entity.StoredFile;
import ru.netology.back.entity.User;
import ru.netology.back.exception.ApiException;
import ru.netology.back.service.AuthService;
import ru.netology.back.service.FileService;

@RestController
public class FileController {
    private static final Logger log = LoggerFactory.getLogger(FileController.class);
    private final FileService fileService;
    private final AuthService authService;

    public FileController(FileService fileService, AuthService authService) {
        this.fileService = fileService;
        this.authService = authService;
    }

    @PostMapping(value = "/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Void> upload(@RequestHeader("auth-token") String token, @RequestParam String filename,
                                       @RequestPart("file") MultipartFile file) {
        User user = authService.requireUser(AuthService.extractRawToken(token));
        fileService.upload(user, filename, file);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/file")
    public ResponseEntity<FileSystemResource> download(@AuthenticationPrincipal Long userId, @RequestParam String filename) {
        FileService.DownloadedFile file = fileService.download(userId, filename);
        String contentType = file.metadata().getContentType();
        try {
            if (contentType == null) contentType = Files.probeContentType(file.path());
        } catch (IOException ex) {
            log.warn("Не удалось определить тип содержимого файла: имя={}", file.metadata().getFilename(), ex);
        }
        if (contentType == null) contentType = MediaType.APPLICATION_OCTET_STREAM_VALUE;
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.metadata().getFilename()).build().toString())
                .body(new FileSystemResource(file.path()));
    }

    @DeleteMapping("/file")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal Long userId, @RequestParam String filename) {
        fileService.delete(userId, filename);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/file")
    public ResponseEntity<Void> rename(@AuthenticationPrincipal Long userId, @RequestParam String filename, @RequestBody RenameRequest request) {
        fileService.rename(userId, filename, request.requestedName());
        return ResponseEntity.ok().build();
    }

    @GetMapping("/list")
    public List<FileResponse> list(@AuthenticationPrincipal Long userId, @RequestParam(defaultValue = "3") int limit) {
        return fileService.list(userId, limit).stream()
                .map(this::toFileResponse)
                .toList();
    }

    private FileResponse toFileResponse(StoredFile file) {
        return new FileResponse(file.getFilename(), file.getSize(), file.getUpdatedAt().toEpochMilli());
    }
}
