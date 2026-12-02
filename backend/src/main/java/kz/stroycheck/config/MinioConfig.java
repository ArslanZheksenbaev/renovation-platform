package kz.stroycheck.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Minio S3 storage configuration properties.
 */
@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "minio")
public class MinioConfig {

    private String endpoint;
    private String accessKey;
    private String secretKey;
    private Buckets buckets = new Buckets();

    @Getter
    @Setter
    public static class Buckets {
        private String documents = "stroycheck-documents";
        private String media = "stroycheck-media";
        private String avatars = "stroycheck-avatars";
    }

    @org.springframework.context.annotation.Bean
    public io.minio.MinioClient minioClient() {
        return io.minio.MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }
}
