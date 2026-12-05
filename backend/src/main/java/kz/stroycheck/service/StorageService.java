package kz.stroycheck.service;

import io.minio.*;
import io.minio.http.Method;
import java.io.InputStream;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Service for file storage operations using MinIO (S3-compatible).
 * <p>
 * Handles upload, download URL generation, and deletion of files
 * across three buckets: documents, media, and avatars.
 * </p>
 */
@Slf4j
@Service
public class StorageService {

    private final MinioClient minioClient;
    private final MinioConfig minioConfig;

    private static final Set<String> ALLOWED_IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> ALLOWED_DOCUMENT_TYPES = Set.of("application/pdf");
    private static final long MAX_FILE_SIZE = 20 * 1024 * 1024; // 20MB

    public StorageService(MinioConfig minioConfig, MinioClient minioClient) {
        this.minioConfig = minioConfig;
        this.minioClient = minioClient;
    }

    /**
     * Upload a file to the specified bucket.
     *
     * @param bucket target bucket name
     * @param file   multipart file to upload
     * @param folder subfolder within the bucket (e.g., "milestones", "avatars")
     * @return object key (path within bucket)
     */
    public String upload(String bucket, MultipartFile file, String folder) {
        validateFile(file);

        String extension = getExtension(file.getOriginalFilename());
        String objectKey = folder + "/" + UUID.randomUUID() + "." + extension;

        try (InputStream is = file.getInputStream()) {
            minioClient.putObject(
                    PutObjectArgs.builder().bucket(bucket).object(objectKey).stream(is, file.getSize(), -1)
                            .contentType(file.getContentType())
                            .build());
            log.info("File uploaded: bucket={}, key={}, size={}", bucket, objectKey, file.getSize());
            return objectKey;
        } catch (Exception e) {
            log.error("Failed to upload file to MinIO: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "File upload error: " + e.getMessage());
        }
    }

    /**
     * Streams a (already validated) file to an exact object key.
     */
    public void uploadWithKey(String bucket, MultipartFile file, String objectKey) {
        try (InputStream is = file.getInputStream()) {
            minioClient.putObject(
                    PutObjectArgs.builder().bucket(bucket).object(objectKey).stream(is, file.getSize(), -1)
                            .contentType(file.getContentType())
                            .build());
            log.info("File uploaded: bucket={}, key={}, size={}", bucket, objectKey, file.getSize());
        } catch (Exception e) {
            log.error("Failed to upload file to MinIO: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "File upload error: " + e.getMessage());
        }
    }

    /**
     * Generate a presigned GET URL for downloading a file (valid for 1 hour).
     *
     * @param bucket bucket name
     * @param key    object key
     * @return presigned URL
     */
    public String getPresignedUrl(String bucket, String key) {
        return getPresignedUrl(bucket, key, 60 * 60);
    }

    /**
     * Generate a presigned GET URL valid for the given number of seconds.
     */
    public String getPresignedUrl(String bucket, String key, int expirySeconds) {
        try {
            return minioClient.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(bucket)
                    .object(key)
                    .expiry(expirySeconds, TimeUnit.SECONDS)
                    .build());
        } catch (Exception e) {
            log.error("Failed to generate presigned URL: {}", e.getMessage(), e);
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "Link generation error");
        }
    }

    /** Stores bytes under an exact key (generated documents: acts, contracts). */
    public void putBytes(String bucket, String key, byte[] bytes, String contentType) {
        try {
            minioClient.putObject(PutObjectArgs.builder().bucket(bucket).object(key).stream(
                            new java.io.ByteArrayInputStream(bytes), bytes.length, -1)
                    .contentType(contentType)
                    .build());
        } catch (Exception e) {
            log.error("Failed to store object: bucket={}, key={}", bucket, key, e);
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "File upload error: " + e.getMessage());
        }
    }

    /** Opens an object for reading; the caller closes the stream. */
    public InputStream download(String bucket, String key) {
        try {
            return minioClient.getObject(
                    GetObjectArgs.builder().bucket(bucket).object(key).build());
        } catch (Exception e) {
            log.error("Failed to read object: bucket={}, key={}", bucket, key, e);
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "File read error: " + e.getMessage());
        }
    }

    /** Reads a whole (small) object, e.g. a photo for a thumbnail. */
    public byte[] downloadBytes(String bucket, String key) {
        try (InputStream is = download(bucket, key)) {
            return is.readAllBytes();
        } catch (java.io.IOException e) {
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "File read error: " + e.getMessage());
        }
    }

    /**
     * Delete a file from the specified bucket.
     */
    public void delete(String bucket, String key) {
        try {
            minioClient.removeObject(
                    RemoveObjectArgs.builder().bucket(bucket).object(key).build());
            log.info("File deleted: bucket={}, key={}", bucket, key);
        } catch (Exception e) {
            log.error("Failed to delete file from MinIO: {}", e.getMessage(), e);
        }
    }

    /**
     * Build a full public URL for an object (for avatars with public access).
     */
    public String getPublicUrl(String bucket, String key) {
        return minioConfig.getEndpoint() + "/" + bucket + "/" + key;
    }

    // ── Validation ─────────────────────────────────────────────

    private void validateFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw new BusinessException(ErrorCode.STORAGE_UPLOAD_FAILED, "File is empty");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new BusinessException(ErrorCode.STORAGE_FILE_TOO_LARGE);
        }
        String contentType = file.getContentType();
        if (contentType != null
                && !ALLOWED_IMAGE_TYPES.contains(contentType)
                && !ALLOWED_DOCUMENT_TYPES.contains(contentType)) {
            throw new BusinessException(ErrorCode.STORAGE_INVALID_FILE_TYPE, "Allowed types: JPEG, PNG, WebP, PDF");
        }
    }

    private String getExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "bin";
        }
        return filename.substring(filename.lastIndexOf(".") + 1).toLowerCase();
    }
}
