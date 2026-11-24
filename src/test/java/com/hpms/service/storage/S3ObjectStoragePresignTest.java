package com.hpms.service.storage;

import com.hpms.exception.AppException;
import com.hpms.service.storage.impl.S3ObjectStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Signing a URL is a local calculation, so the real S3 adapter can be checked without AWS: throw-away credentials
 * sign URLs, and what is checked is what the browser will be told to do. Calls that reach S3 are replaced by a mock.
 */
class S3ObjectStoragePresignTest {

    private static final String BUCKET = "unit-test-bucket";
    private static final String KEY = "dev/paraclinical/CTCLS-26-0001/3f2b8f5e-0c0a-4a39-bd0f-0d2f3a1c9e11.pdf";

    private S3Client client;
    private S3Presigner presigner;
    private S3ObjectStorage storage;

    @BeforeEach
    void setUp() {
        StaticCredentialsProvider credentials =
                StaticCredentialsProvider.create(AwsBasicCredentials.create("AKIATESTONLY", "test-secret-not-real"));
        presigner = S3Presigner.builder().region(Region.AP_SOUTHEAST_2).credentialsProvider(credentials).build();
        client = mock(S3Client.class);
        storage = new S3ObjectStorage(client, presigner, BUCKET, Duration.ofMinutes(5));
    }

    @AfterEach
    void tearDown() {
        presigner.close();
    }

    @Test
    @DisplayName("A single upload URL should name the bucket and key, expire in five minutes and sign the type and size")
    void singleUploadUrl() {
        String url = storage.presignSingleUpload(KEY, "application/pdf", 2048);

        assertThat(url).startsWith("https://" + BUCKET + ".s3.ap-southeast-2.amazonaws.com/" + KEY + "?")
                .contains("X-Amz-Expires=300")
                .contains("X-Amz-Signature=")
                .contains("X-Amz-SignedHeaders=")
                .containsIgnoringCase("content-length")
                .containsIgnoringCase("content-type");
        assertThat(url).doesNotContain("test-secret-not-real");
    }

    @Test
    @DisplayName("A part URL should carry the upload id and the part number")
    void partUrl() {
        String url = storage.presignPart(KEY, "upload-123", 2);

        assertThat(url).startsWith("https://" + BUCKET + ".s3.ap-southeast-2.amazonaws.com/" + KEY + "?")
                .contains("partNumber=2").contains("uploadId=upload-123").contains("X-Amz-Signature=");
    }

    @Test
    @DisplayName("A download URL should show the file inline under its own name, with nothing injectable in the header")
    void downloadUrl() {
        String url = storage.presignDownload(KEY, "kết quả\r\nSet-Cookie: x=1.pdf", "application/pdf");

        assertThat(url).contains("response-content-type=application%2Fpdf")
                .contains("response-content-disposition=")
                .contains("inline")
                .contains("X-Amz-Signature=")
                .doesNotContain("\r").doesNotContain("\n");
        // the name is percent-encoded inside the signed value, so it cannot add a header of its own
        assertThat(url).doesNotContain("Set-Cookie: x=1");
    }

    @Test
    @DisplayName("A missing object should be reported as empty, not as an outage")
    void missingObject() {
        S3Exception notFound = (S3Exception) S3Exception.builder().statusCode(404).message("Not Found").build();
        when(client.headObject(any(software.amazon.awssdk.services.s3.model.HeadObjectRequest.class))).thenThrow(notFound);

        assertThat(storage.stat(KEY)).isEmpty();
    }

    @Test
    @DisplayName("Any other failure of the store should become one 503 that carries no internal detail")
    void outage() {
        S3Exception denied = (S3Exception) S3Exception.builder().statusCode(403).message("secret internal detail").build();
        when(client.headObject(any(software.amazon.awssdk.services.s3.model.HeadObjectRequest.class))).thenThrow(denied);

        assertThatThrownBy(() -> storage.stat(KEY))
                .isInstanceOf(AppException.class)
                .hasMessageNotContaining("secret internal detail")
                .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo("SYS_013"));
    }
}
