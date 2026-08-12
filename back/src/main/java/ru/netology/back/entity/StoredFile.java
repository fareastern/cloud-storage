package ru.netology.back.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "files", uniqueConstraints = @UniqueConstraint(name = "uq_files_user_filename", columnNames = {"user_id", "filename"}))
public class StoredFile {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;
    @Column(nullable = false, length = 255)
    private String filename;
    @Column(name = "storage_key", nullable = false, unique = true, length = 100)
    private String storageKey;
    @Column(nullable = false)
    private long size;
    @Column(name = "content_type", length = 255)
    private String contentType;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    protected StoredFile() {
    }

    public StoredFile(User user, String filename, String storageKey, long size, String contentType) {
        this.user = user;
        this.filename = filename;
        this.storageKey = storageKey;
        this.size = size;
        this.contentType = contentType;
    }

    public String getFilename() {
        return filename;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public long getSize() {
        return size;
    }

    public String getContentType() {
        return contentType;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void rename(String newName) {
        filename = newName;
        updatedAt = Instant.now();
    }
}
