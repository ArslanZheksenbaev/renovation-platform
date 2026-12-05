package kz.stroycheck.config;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.SetBucketPolicyArgs;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Creates the MinIO buckets on startup if they do not exist yet and makes the avatars bucket
 * publicly readable. Replaces the docker-compose {@code minio-init} job in environments
 * (e.g. Railway) where there is no init container.
 * <p>
 * Failures are logged, not thrown: storage being down must not prevent the API from starting.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "minio.auto-create-buckets", havingValue = "true", matchIfMissing = true)
public class MinioBucketInitializer {

    private static final String PUBLIC_READ_POLICY =
            """
            {"Version":"2012-10-17","Statement":[{"Effect":"Allow","Principal":{"AWS":["*"]},\
            "Action":["s3:GetObject"],"Resource":["arn:aws:s3:::%s/*"]}]}""";

    private final MinioClient minioClient;
    private final MinioConfig minioConfig;

    @EventListener(ApplicationReadyEvent.class)
    public void initBuckets() {
        MinioConfig.Buckets buckets = minioConfig.getBuckets();
        try {
            for (String bucket : List.of(buckets.getDocuments(), buckets.getMedia(), buckets.getAvatars())) {
                if (!minioClient.bucketExists(
                        BucketExistsArgs.builder().bucket(bucket).build())) {
                    minioClient.makeBucket(
                            MakeBucketArgs.builder().bucket(bucket).build());
                    log.info("MinIO bucket created: {}", bucket);
                }
            }
            minioClient.setBucketPolicy(SetBucketPolicyArgs.builder()
                    .bucket(buckets.getAvatars())
                    .config(PUBLIC_READ_POLICY.formatted(buckets.getAvatars()))
                    .build());
        } catch (Exception e) {
            log.warn("MinIO bucket initialization failed: {}", e.getMessage());
        }
    }
}
