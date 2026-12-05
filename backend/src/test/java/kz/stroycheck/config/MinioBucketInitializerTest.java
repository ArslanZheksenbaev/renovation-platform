package kz.stroycheck.config;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.SetBucketPolicyArgs;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MinioBucketInitializerTest {

    @Mock
    private MinioClient minioClient;

    private MinioBucketInitializer initializer() {
        return new MinioBucketInitializer(minioClient, new MinioConfig());
    }

    @Test
    void initBuckets_CreatesMissingBucketsAndSetsAvatarPolicy() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false, true, false);

        initializer().initBuckets();

        verify(minioClient, times(2)).makeBucket(any(MakeBucketArgs.class));
        verify(minioClient).setBucketPolicy(any(SetBucketPolicyArgs.class));
    }

    @Test
    void initBuckets_StorageUnavailable_DoesNotThrow() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class)))
                .thenThrow(new RuntimeException("connection refused"));

        initializer().initBuckets();

        verify(minioClient, never()).makeBucket(any(MakeBucketArgs.class));
    }
}
