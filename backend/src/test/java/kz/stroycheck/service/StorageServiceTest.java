package kz.stroycheck.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import kz.stroycheck.config.MinioConfig;
import kz.stroycheck.exception.BusinessException;
import kz.stroycheck.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class StorageServiceTest {

    @Mock
    private MinioClient minioClient;

    @Mock
    private MinioConfig minioConfig;

    @InjectMocks
    private StorageService storageService;

    @BeforeEach
    void setUp() {}

    @Test
    void upload_Success() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "test.jpg", "image/jpeg", "content".getBytes());

        when(minioClient.putObject(any(PutObjectArgs.class))).thenReturn(null);

        String key = storageService.upload("bucket", file, "folder");

        assertNotNull(key);
        assertTrue(key.startsWith("folder/"));
        assertTrue(key.endsWith(".jpg"));
        verify(minioClient).putObject(any(PutObjectArgs.class));
    }

    @Test
    void upload_EmptyFile() {
        MockMultipartFile file = new MockMultipartFile("file", "test.jpg", "image/jpeg", new byte[0]);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> storageService.upload("bucket", file, "folder"));
        assertEquals(ErrorCode.STORAGE_UPLOAD_FAILED, ex.getErrorCode());
    }

    @Test
    void upload_InvalidType() {
        MockMultipartFile file = new MockMultipartFile("file", "test.txt", "text/plain", "content".getBytes());

        BusinessException ex =
                assertThrows(BusinessException.class, () -> storageService.upload("bucket", file, "folder"));
        assertEquals(ErrorCode.STORAGE_INVALID_FILE_TYPE, ex.getErrorCode());
    }

    @Test
    void upload_TooLarge() {
        byte[] largeContent = new byte[21 * 1024 * 1024]; // 21MB
        MockMultipartFile file = new MockMultipartFile("file", "test.jpg", "image/jpeg", largeContent);

        BusinessException ex =
                assertThrows(BusinessException.class, () -> storageService.upload("bucket", file, "folder"));
        assertEquals(ErrorCode.STORAGE_FILE_TOO_LARGE, ex.getErrorCode());
    }

    @Test
    void upload_ThrowsOnMinioError() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "test.jpg", "image/jpeg", "content".getBytes());

        when(minioClient.putObject(any(PutObjectArgs.class))).thenThrow(new RuntimeException("MinIO Error"));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> storageService.upload("bucket", file, "folder"));
        assertEquals(ErrorCode.STORAGE_UPLOAD_FAILED, ex.getErrorCode());
    }

    @Test
    void getPresignedUrl_Success() throws Exception {
        when(minioClient.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class)))
                .thenReturn("http://presigned");

        String url = storageService.getPresignedUrl("bucket", "key");

        assertEquals("http://presigned", url);
    }

    @Test
    void getPresignedUrl_ThrowsOnError() throws Exception {
        when(minioClient.getPresignedObjectUrl(any(GetPresignedObjectUrlArgs.class)))
                .thenThrow(new RuntimeException("Error"));

        BusinessException ex =
                assertThrows(BusinessException.class, () -> storageService.getPresignedUrl("bucket", "key"));
        assertEquals(ErrorCode.STORAGE_UPLOAD_FAILED, ex.getErrorCode());
    }

    @Test
    void delete_Success() throws Exception {
        doNothing().when(minioClient).removeObject(any(RemoveObjectArgs.class));

        assertDoesNotThrow(() -> storageService.delete("bucket", "key"));
        verify(minioClient).removeObject(any(RemoveObjectArgs.class));
    }

    @Test
    void delete_SwallowsException() throws Exception {
        doThrow(new RuntimeException("Error")).when(minioClient).removeObject(any(RemoveObjectArgs.class));

        assertDoesNotThrow(() -> storageService.delete("bucket", "key"));
        verify(minioClient).removeObject(any(RemoveObjectArgs.class));
    }

    @Test
    void getPublicUrl_Success() {
        when(minioConfig.getEndpoint()).thenReturn("http://minio");

        String url = storageService.getPublicUrl("bucket", "key");

        assertEquals("http://minio/bucket/key", url);
    }
}
