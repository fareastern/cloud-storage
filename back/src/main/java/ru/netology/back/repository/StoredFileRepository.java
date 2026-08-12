package ru.netology.back.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import ru.netology.back.entity.StoredFile;

public interface StoredFileRepository extends JpaRepository<StoredFile, Long> {
    Optional<StoredFile> findByUserIdAndFilename(Long userId, String filename);

    boolean existsByUserIdAndFilename(Long userId, String filename);

    List<StoredFile> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);
}
