package ru.netology.back.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;
import ru.netology.back.entity.StoredFile;
import ru.netology.back.entity.User;
import ru.netology.back.exception.ApiException;
import ru.netology.back.repository.StoredFileRepository;
import ru.netology.back.storage.FileStorage;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class FileServiceTest {
    @Mock
    StoredFileRepository files;
    @Mock
    FileStorage storage;
    @Mock
    User user;
    @Mock
    MultipartFile upload;
    private FileService service;

    @BeforeEach
    void setUp() throws IOException {
        service = new FileService(files, storage);
        when(user.getId()).thenReturn(1L);
        when(upload.isEmpty()).thenReturn(false);
        when(upload.getInputStream()).thenReturn(new ByteArrayInputStream("data".getBytes()));
        when(upload.getSize()).thenReturn(4L);
    }

    @Test
    void rejectsDuplicateFilenameBeforeWritingPhysicalFile() {
        when(files.existsByUserIdAndFilename(1L, "duplicate.txt")).thenReturn(true);

        assertThatThrownBy(() -> service.upload(user, "duplicate.txt", upload))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);

        verifyNoInteractions(storage);
        verify(files, never()).saveAndFlush(any());
    }

    @Test
    void returnsServerErrorWhenFilesystemWriteFails() throws IOException {
        doThrow(new IOException("disk unavailable")).when(storage).store(eq(1L), anyString(), any());

        assertThatThrownBy(() -> service.upload(user, "write-failure.txt", upload))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);

        verify(files, never()).saveAndFlush(any());
    }

    @Test
    void removesPhysicalFileWhenMetadataSaveFails() throws IOException {
        doThrow(new RuntimeException("database unavailable")).when(files).saveAndFlush(any());

        assertThatThrownBy(() -> service.upload(user, "metadata-failure.txt", upload))
                .isInstanceOf(RuntimeException.class);

        verify(storage).store(eq(1L), anyString(), any());
        verify(storage).delete(eq(1L), anyString());
    }

    @Test
    void rollsBackMetadataOperationWhenFilesystemDeleteFails() throws IOException {
        StoredFile stored = new StoredFile(user, "delete-failure.txt", "00000000-0000-0000-0000-000000000000", 4, null);
        when(files.findByUserIdAndFilename(1L, "delete-failure.txt")).thenReturn(Optional.of(stored));
        doThrow(new IOException("disk unavailable")).when(storage).delete(1L, stored.getStorageKey());

        assertThatThrownBy(() -> service.delete(1L, "delete-failure.txt"))
                .isInstanceOf(ApiException.class)
                .extracting(ex -> ((ApiException) ex).getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);

        verify(files).delete(stored);
    }
}
