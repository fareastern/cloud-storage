package ru.netology.back.service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import ru.netology.back.entity.StoredFile;
import ru.netology.back.entity.User;
import ru.netology.back.exception.ApiException;
import ru.netology.back.repository.StoredFileRepository;
import ru.netology.back.storage.FileStorage;

@Service
public class FileService {
    private static final Logger log = LoggerFactory.getLogger(FileService.class);
    private final StoredFileRepository files;
    private final FileStorage storage;

    public FileService(StoredFileRepository files, FileStorage storage) {
        this.files = files;
        this.storage = storage;
    }

    @Transactional
    public void upload(User user, String filename, MultipartFile upload) {
        validateFilename(filename);
        if (upload == null || upload.isEmpty())
            throw new ApiException(HttpStatus.BAD_REQUEST, "Файл не может быть пустым");
        if (files.existsByUserIdAndFilename(user.getId(), filename))
            throw new ApiException(HttpStatus.BAD_REQUEST, "Файл с таким именем уже существует");
        String storageKey = UUID.randomUUID().toString();
        boolean stored = false;
        try {
            storage.store(user.getId(), storageKey, upload.getInputStream());
            stored = true;
            files.saveAndFlush(new StoredFile(user, filename, storageKey, upload.getSize(), upload.getContentType()));
        } catch (IOException ex) {
            log.error("Не удалось записать файл: пользователь={}, имя={}", user.getId(), filename, ex);
            deleteStoredFileQuietly(user.getId(), storageKey, stored);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось сохранить файл");
        } catch (RuntimeException ex) {
            log.warn("Не удалось сохранить метаданные файла, выполнена компенсация: пользователь={}, имя={}",user.getId(), filename);
            deleteStoredFileQuietly(user.getId(), storageKey, stored);
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public DownloadedFile download(long userId, String filename) {
        StoredFile file = findOwned(userId, filename);
        try {
            return new DownloadedFile(file, storage.resolve(userId, file.getStorageKey()));
        } catch (IllegalArgumentException ex) {
            log.error("Файл из метаданных не найден в хранилище: пользователь={}, имя={}", userId, filename, ex);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Файл недоступен");
        }
    }

    @Transactional
    public void delete(long userId, String filename) {
        StoredFile file = findOwned(userId, filename);
        try {
            files.delete(file);
            storage.delete(userId, file.getStorageKey());
        } catch (IOException ex) {
            log.error("Не удалось удалить файл из хранилища: пользователь={}, имя={}", userId, filename, ex);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось удалить файл");
        }
    }

    @Transactional
    public void rename(long userId, String filename, String newName) {
        validateFilename(newName);
        StoredFile file = findOwned(userId, filename);
        if (!filename.equals(newName) && files.existsByUserIdAndFilename(userId, newName)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Файл с таким именем уже существует");
        }
        file.rename(newName);
    }

    @Transactional(readOnly = true)
    public List<StoredFile> list(long userId, int limit) {
        if (limit < 1 || limit > 1000)
            throw new ApiException(HttpStatus.BAD_REQUEST, "Параметр limit должен быть от 1 до 1000");
        return files.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, limit));
    }

    private StoredFile findOwned(long userId, String filename) {
        validateFilename(filename);
        return files.findByUserIdAndFilename(userId, filename)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "Файл не найден"));
    }

    public static void validateFilename(String filename) {
        if (filename == null || filename.isBlank() || filename.length() > 255 ||
                filename.equals(".") || filename.equals("..") || filename.contains("/") ||
                filename.contains("\\") || filename.chars().anyMatch(Character::isISOControl)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Некорректное имя файла");
        }
    }

    private void deleteStoredFileQuietly(long userId, String storageKey, boolean stored) {
        if (!stored) return;
        try {
            storage.delete(userId, storageKey);
        } catch (IOException ex) {
            log.warn("Не удалось удалить файл компенсации: пользователь={}, ключ={}", userId, storageKey, ex);
        }
    }

    public record DownloadedFile(StoredFile metadata, Path path) {
    }
}
