package com.hpms.service.storage;

import java.util.List;
import java.util.Optional;

/**
 * The object store that holds uploaded files. The browser sends file bytes straight to it through signed URLs, so
 * the backend never carries a file upload; it only signs the URLs and later checks what arrived.
 *
 * <p>Every method takes the full object key. The caller is responsible for only passing keys that
 * {@link ObjectKeyPolicy} accepts. A failure of the store itself is reported as an {@code AppException} with
 * {@code SystemErrorCode.STORAGE_UNAVAILABLE}.
 */
public interface ObjectStorage {

    /** Signed URL for one {@code PUT} that stores the whole object; the request must carry this exact type and size. */
    String presignSingleUpload(String key, String contentType, long sizeBytes);

    /** Starts a multipart upload and returns its upload id. */
    String initiateMultipartUpload(String key, String contentType);

    /** Signed URL for one {@code PUT} of part {@code partNumber} (1-based) of a multipart upload. */
    String presignPart(String key, String uploadId, int partNumber);

    /**
     * Finalises a multipart upload by joining the parts the browser already sent directly to S3.
     *
     * <p><b>Why the backend calls this, not the browser:</b> the browser uploads each part straight to S3 through a
     * short-lived presigned URL ({@link #presignPart}), so file bytes never pass through the application server.
     * However, the S3 {@code CompleteMultipartUpload} API requires AWS credentials that must never be shared with a
     * browser; it is therefore always the backend that calls it, after the browser reports back the ETag of every part
     * it uploaded. The browser cannot complete an upload on its own.
     */
    void completeMultipartUpload(String key, String uploadId, List<UploadedPart> parts);

    /** Discards a multipart upload and the parts already sent. Harmless when it no longer exists. */
    void abortMultipartUpload(String key, String uploadId);

    /** Size and type of the stored object; empty when there is no such object. */
    Optional<StoredObject> stat(String key);

    /** The first {@code length} bytes of the object (fewer when it is shorter). */
    byte[] readHead(String key, int length);

    /** SHA-256 of the whole object as lower-case hex, computed by reading it once. */
    String sha256(String key);

    /** Removes the object. Harmless when it does not exist. */
    void delete(String key);

    /** Signed URL to view the object, valid for a short time. */
    String presignDownload(String key, String fileName, String contentType);
}
