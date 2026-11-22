package com.hpms.service.storage.impl;

import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.StoredObject;
import com.hpms.service.storage.UploadedPart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.AbortMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompleteMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.CompletedMultipartUpload;
import software.amazon.awssdk.services.s3.model.CompletedPart;
import software.amazon.awssdk.services.s3.model.CreateMultipartUploadRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.NoSuchUploadException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.UploadPartRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.UploadPartPresignRequest;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * {@link ObjectStorage} on Amazon S3. Credentials come from the AWS default provider chain (environment variables
 * {@code AWS_ACCESS_KEY_ID} and {@code AWS_SECRET_ACCESS_KEY} on a developer machine, an IAM role on AWS), never from
 * application code.
 */
public class S3ObjectStorage implements ObjectStorage {

    private static final Logger log = LoggerFactory.getLogger(S3ObjectStorage.class);
    private static final int HASH_BUFFER_BYTES = 64 * 1024;
    private static final Set<String> REJECTED_COMPLETION =
            Set.of("InvalidPart", "InvalidPartOrder", "NoSuchUpload", "EntityTooSmall");

    private final S3Client s3;
    private final S3Presigner presigner;
    private final String bucket;
    private final Duration urlTtl;

    public S3ObjectStorage(S3Client s3, S3Presigner presigner, String bucket, Duration urlTtl) {
        this.s3 = s3;
        this.presigner = presigner;
        this.bucket = bucket;
        this.urlTtl = urlTtl;
    }

    @Override
    public String presignSingleUpload(String key, String contentType, long sizeBytes) {
        return call(() -> presigner.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(urlTtl)
                .putObjectRequest(PutObjectRequest.builder()
                        .bucket(bucket).key(key).contentType(contentType).contentLength(sizeBytes).build())
                .build()).url().toString());
    }

    @Override
    public String initiateMultipartUpload(String key, String contentType) {
        return call(() -> s3.createMultipartUpload(CreateMultipartUploadRequest.builder()
                .bucket(bucket).key(key).contentType(contentType).build()).uploadId());
    }

    @Override
    public String presignPart(String key, String uploadId, int partNumber) {
        return call(() -> presigner.presignUploadPart(UploadPartPresignRequest.builder()
                .signatureDuration(urlTtl)
                .uploadPartRequest(UploadPartRequest.builder()
                        .bucket(bucket).key(key).uploadId(uploadId).partNumber(partNumber).build())
                .build()).url().toString());
    }

    /**
     * {@inheritDoc}
     *
     * <p>Idempotent on the S3 side: when the upload was already joined (the browser retried a completion whose 200
     * was lost in transit) S3 returns {@code NoSuchUpload} but the object is there, so the method returns normally
     * rather than propagating an error.
     */
    @Override
    public void completeMultipartUpload(String key, String uploadId, List<UploadedPart> parts) {
        List<CompletedPart> completed = parts.stream()
                .map(part -> CompletedPart.builder().partNumber(part.partNumber()).eTag(part.eTag()).build())
                .toList();
        call(() -> {
            try {
                return s3.completeMultipartUpload(CompleteMultipartUploadRequest.builder()
                        .bucket(bucket).key(key).uploadId(uploadId)
                        .multipartUpload(CompletedMultipartUpload.builder().parts(completed).build())
                        .build());
            } catch (S3Exception e) {
                // wrong part list or ETags, or an upload that no longer exists: what the browser sent, not an outage
                if (e.awsErrorDetails() != null && "NoSuchUpload".equals(e.awsErrorDetails().errorCode())
                        && objectExists(key)) {
                    // the upload was already joined (a retry of a completion whose answer was lost): the object is there
                    return null;
                }
                if (e.awsErrorDetails() != null && REJECTED_COMPLETION.contains(e.awsErrorDetails().errorCode())) {
                    throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                            "Phiên tải lên không hợp lệ hoặc đã hết hạn. Vui lòng tải lại tệp");
                }
                throw e;
            }
        });
    }

    private boolean objectExists(String key) {
        try {
            s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
            return true;
        } catch (S3Exception notThere) {
            return false;
        }
    }

    @Override
    public void abortMultipartUpload(String key, String uploadId) {
        try {
            call(() -> s3.abortMultipartUpload(AbortMultipartUploadRequest.builder()
                    .bucket(bucket).key(key).uploadId(uploadId).build()));
        } catch (RuntimeException alreadyGone) {
            if (!(alreadyGone.getCause() instanceof NoSuchUploadException)) {
                throw alreadyGone;
            }
        }
    }

    @Override
    public Optional<StoredObject> stat(String key) {
        return call(() -> {
            try {
                HeadObjectResponse head = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(key).build());
                return Optional.of(new StoredObject(head.contentLength(), head.contentType()));
            } catch (NoSuchKeyException missing) {
                return Optional.empty();
            } catch (S3Exception e) {
                if (e.statusCode() == 404) {
                    return Optional.empty();
                }
                throw e;
            }
        });
    }

    @Override
    public byte[] readHead(String key, int length) {
        return call(() -> s3.getObjectAsBytes(GetObjectRequest.builder()
                .bucket(bucket).key(key).range("bytes=0-" + (length - 1)).build()).asByteArray());
    }

    @Override
    public String sha256(String key) {
        return call(() -> {
            MessageDigest digest = newSha256();
            try (ResponseInputStream<GetObjectResponse> object =
                         s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build())) {
                feed(digest, object);
            } catch (IOException e) {
                throw new IllegalStateException("could not read the stored object", e);
            }
            return HexFormat.of().formatHex(digest.digest());
        });
    }

    @Override
    public void delete(String key) {
        call(() -> s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build()));
    }

    @Override
    public String presignDownload(String key, String fileName, String contentType) {
        String encodedName = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        return call(() -> presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(urlTtl)
                .getObjectRequest(GetObjectRequest.builder()
                        .bucket(bucket).key(key)
                        .responseContentType(contentType)
                        .responseContentDisposition("inline; filename*=UTF-8''" + encodedName)
                        .build())
                .build()).url().toString());
    }

    private static void feed(MessageDigest digest, InputStream in) throws IOException {
        byte[] buffer = new byte[HASH_BUFFER_BYTES];
        int read;
        while ((read = in.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
        }
    }

    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", e);
        }
    }

    /** Runs a store call; any failure of the store or the network becomes one 503 that leaks nothing internal. */
    private static <T> T call(Supplier<T> action) {
        try {
            return action.get();
        } catch (SdkException | IllegalStateException e) {
            log.warn("Object storage call failed: {}", e.getClass().getSimpleName());
            throw new AppException(SystemErrorCode.STORAGE_UNAVAILABLE, e);
        }
    }
}
