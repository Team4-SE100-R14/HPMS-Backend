package com.hpms.config;

import com.hpms.constant.PropertyKeys;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.impl.S3ObjectStorage;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * Builds the S3 clients. Fails fast on a missing bucket so a misconfigured node never starts. The credentials are
 * not handled here: {@link DefaultCredentialsProvider} finds them in the environment or the instance role.
 */
@Configuration
@EnableConfigurationProperties({StorageProperties.class, UploadLimitsProperties.class})
public class StorageConfig {

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = PropertyKeys.STORAGE_TYPE, havingValue = PropertyKeys.STORAGE_S3, matchIfMissing = true)
    public S3Client s3Client(StorageProperties properties) {
        return S3Client.builder()
                .region(region(properties))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .build();
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = PropertyKeys.STORAGE_TYPE, havingValue = PropertyKeys.STORAGE_S3, matchIfMissing = true)
    public S3Presigner s3Presigner(StorageProperties properties) {
        return S3Presigner.builder()
                .region(region(properties))
                .credentialsProvider(DefaultCredentialsProvider.builder().build())
                .build();
    }

    @Bean
    @ConditionalOnProperty(name = PropertyKeys.STORAGE_TYPE, havingValue = PropertyKeys.STORAGE_S3, matchIfMissing = true)
    public ObjectStorage objectStorage(S3Client client, S3Presigner presigner, StorageProperties properties) {
        if (properties.bucket() == null || properties.bucket().isBlank()) {
            throw new IllegalStateException("HPMS_S3_BUCKET is required: the bucket that stores paraclinical files");
        }
        return new S3ObjectStorage(client, presigner, properties.bucket().strip(), properties.urlTtl());
    }

    private static Region region(StorageProperties properties) {
        if (properties.region() == null || properties.region().isBlank()) {
            throw new IllegalStateException("AWS_REGION is required: the region of the S3 bucket");
        }
        return Region.of(properties.region().strip());
    }
}
