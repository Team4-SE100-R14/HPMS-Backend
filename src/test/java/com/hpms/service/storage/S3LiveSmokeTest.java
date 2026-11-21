package com.hpms.service.storage;

import com.hpms.config.StorageConfig;
import com.hpms.config.StorageProperties;
import com.hpms.service.storage.impl.S3ObjectStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetBucketCorsRequest;
import software.amazon.awssdk.services.s3.model.GetBucketLifecycleConfigurationRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the real S3 adapter against the real bucket. It is skipped unless {@code HPMS_S3_LIVE_TEST=yes}, so a normal
 * {@code ./mvnw test} never touches AWS.
 *
 * <p>To run it, put the AWS credentials and the bucket in the environment and name this test:
 * <pre>
 * export AWS_ACCESS_KEY_ID=... AWS_SECRET_ACCESS_KEY=... HPMS_S3_BUCKET=... HPMS_S3_LIVE_TEST=yes
 * ./mvnw -Dtest=S3LiveSmokeTest test
 * </pre>
 *
 * <p>The bucket may be shared with production, so the test writes only under {@code dev/}, in a folder with a random
 * name, and deletes everything it wrote (it fails if an object is still there afterwards). It never prints a URL or a
 * credential. What it covers: a single signed {@code PUT}, a two-part multipart upload, size/type/head bytes/SHA-256 as
 * the backend reads them, the view URL, and that S3 refuses an upload whose {@code Content-Type} differs from the
 * signed one. It cannot check the bucket's CORS rule, which only a browser exercises.
 */
@EnabledIfEnvironmentVariable(named = "HPMS_S3_LIVE_TEST", matches = "yes")
class S3LiveSmokeTest {

    private static final String BUCKET = System.getenv("HPMS_S3_BUCKET");
    private static final String REGION = "ap-southeast-2";

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void realBucket() throws Exception {
        StorageProperties props = new StorageProperties("s3", BUCKET, REGION, "dev", Duration.ofMinutes(5));
        StorageConfig config = new StorageConfig();
        try (S3Client client = config.s3Client(props); S3Presigner presigner = config.s3Presigner(props)) {
            S3ObjectStorage storage = new S3ObjectStorage(client, presigner, BUCKET, props.urlTtl());
            ObjectKeyPolicy keys = new ObjectKeyPolicy(props);
            String folder = "LIVE-SMOKE-" + UUID.randomUUID();
            List<String> written = new ArrayList<>();
            List<String[]> openUploads = new ArrayList<>();
            try {
                singleUpload(storage, keys, folder, written);
                wrongContentTypeIsRefused(storage, keys, folder, written);
                multipartUpload(storage, keys, folder, written, openUploads);
                reportBucketPolicy(client);
            } finally {
                for (String[] upload : openUploads) {
                    storage.abortMultipartUpload(upload[0], upload[1]);
                }
                for (String key : written) {
                    storage.delete(key);
                }
                for (String key : written) {
                    assertThat(storage.stat(key)).as("cleanup of %s", key).isEmpty();
                }
                System.out.println("LIVE: cleanup done, " + written.size() + " object(s) removed and confirmed gone");
            }
        }
    }

    private void singleUpload(S3ObjectStorage storage, ObjectKeyPolicy keys, String folder, List<String> written)
            throws Exception {
        byte[] pdf = ("%PDF-1.7\nhpms live smoke test, safe to delete\n").getBytes(StandardCharsets.US_ASCII);
        String key = keys.newKey("paraclinical", folder, "pdf");
        written.add(key);

        String url = storage.presignSingleUpload(key, "application/pdf", pdf.length);
        HttpResponse<String> put = http.send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/pdf").PUT(HttpRequest.BodyPublishers.ofByteArray(pdf)).build(),
                HttpResponse.BodyHandlers.ofString());
        System.out.println("LIVE: single PUT status " + put.statusCode());
        assertThat(put.statusCode()).isEqualTo(200);

        StoredObject stat = storage.stat(key).orElseThrow();
        System.out.println("LIVE: stat size=" + stat.sizeBytes() + " type=" + stat.contentType());
        assertThat(stat.sizeBytes()).isEqualTo(pdf.length);
        assertThat(stat.contentType()).isEqualTo("application/pdf");
        assertThat(new String(storage.readHead(key, 5), StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(storage.sha256(key)).isEqualTo(sha256(pdf));
        System.out.println("LIVE: head bytes and SHA-256 match");

        String view = storage.presignDownload(key, "kết quả.pdf", "application/pdf");
        HttpResponse<byte[]> get = http.send(HttpRequest.newBuilder(URI.create(view)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        System.out.println("LIVE: download status " + get.statusCode() + " disposition="
                + get.headers().firstValue("Content-Disposition").orElse("-"));
        assertThat(get.statusCode()).isEqualTo(200);
        assertThat(get.body()).isEqualTo(pdf);
    }

    private void wrongContentTypeIsRefused(S3ObjectStorage storage, ObjectKeyPolicy keys, String folder,
                                           List<String> written) throws Exception {
        byte[] bytes = "%PDF-1.7\nx".getBytes(StandardCharsets.US_ASCII);
        String key = keys.newKey("paraclinical", folder, "pdf");
        written.add(key);
        String url = storage.presignSingleUpload(key, "application/pdf", bytes.length);

        HttpResponse<String> put = http.send(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "text/html").PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(),
                HttpResponse.BodyHandlers.ofString());
        System.out.println("LIVE: PUT with a different Content-Type than signed -> status " + put.statusCode());
        assertThat(put.statusCode()).isEqualTo(403);
        assertThat(storage.stat(key)).isEmpty();
    }

    private void multipartUpload(S3ObjectStorage storage, ObjectKeyPolicy keys, String folder, List<String> written,
                                 List<String[]> openUploads) throws Exception {
        int partSize = 5 * 1024 * 1024;
        byte[] whole = new byte[partSize + 1024];
        byte[] magic = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(magic, 0, whole, 0, magic.length);
        String key = keys.newKey("paraclinical", folder, "pdf");
        written.add(key);

        String uploadId = storage.initiateMultipartUpload(key, "application/pdf");
        openUploads.add(new String[]{key, uploadId});
        List<UploadedPart> parts = new ArrayList<>();
        int[][] ranges = {{0, partSize}, {partSize, whole.length}};
        for (int number = 1; number <= 2; number++) {
            byte[] slice = Arrays.copyOfRange(whole, ranges[number - 1][0], ranges[number - 1][1]);
            HttpResponse<String> put = http.send(HttpRequest.newBuilder(URI.create(storage.presignPart(key, uploadId, number)))
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(slice)).build(), HttpResponse.BodyHandlers.ofString());
            String eTag = put.headers().firstValue("ETag").orElse(null);
            System.out.println("LIVE: part " + number + " status " + put.statusCode() + " ETag header readable="
                    + (eTag != null));
            assertThat(put.statusCode()).isEqualTo(200);
            assertThat(eTag).isNotNull();
            parts.add(new UploadedPart(number, eTag));
        }
        storage.completeMultipartUpload(key, uploadId, parts);
        openUploads.clear();

        // a retry of a completion whose answer was lost must not fail: the upload is already joined
        storage.completeMultipartUpload(key, uploadId, parts);
        System.out.println("LIVE: second completion of the same upload accepted");

        StoredObject stat = storage.stat(key).orElseThrow();
        System.out.println("LIVE: multipart object size=" + stat.sizeBytes());
        assertThat(stat.sizeBytes()).isEqualTo(whole.length);
        assertThat(storage.sha256(key)).isEqualTo(sha256(whole));
        System.out.println("LIVE: multipart SHA-256 matches");
    }

    /** Reads the bucket's CORS and lifecycle settings when the key is allowed to, to tell what is still to be set up. */
    private void reportBucketPolicy(S3Client client) {
        try {
            var rules = client.getBucketCors(GetBucketCorsRequest.builder().bucket(BUCKET).build()).corsRules();
            rules.forEach(rule -> System.out.println("LIVE: CORS origins=" + rule.allowedOrigins() + " methods="
                    + rule.allowedMethods() + " exposed=" + rule.exposeHeaders()));
        } catch (S3Exception e) {
            System.out.println("LIVE: CORS not readable or not set: " + e.awsErrorDetails().errorCode());
        }
        try {
            var rules = client.getBucketLifecycleConfiguration(
                    GetBucketLifecycleConfigurationRequest.builder().bucket(BUCKET).build()).rules();
            rules.forEach(rule -> System.out.println("LIVE: lifecycle rule status=" + rule.status()
                    + " abortIncompleteMultipart=" + rule.abortIncompleteMultipartUpload()));
        } catch (S3Exception e) {
            System.out.println("LIVE: lifecycle not readable or not set: " + e.awsErrorDetails().errorCode());
        }
    }

    private static String sha256(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
