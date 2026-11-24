package com.hpms.dto.response.paraclinical;

import java.util.List;
import java.util.Map;

/**
 * Where and how the browser sends one file. The bytes go straight to the object store, never through this backend.
 *
 * <ul>
 *   <li>{@code SINGLE}: one {@code PUT} of the whole file to {@code url} with exactly {@code headers}.</li>
 *   <li>{@code MULTIPART}: one {@code PUT} per entry of {@code parts} to its URL, each carrying
 *       {@code partSizeBytes} bytes of the file (the last one the rest), then {@code complete} with the
 *       {@code ETag} response header of every part.</li>
 * </ul>
 * Either way the browser finishes by calling {@code complete} with {@code key}; the file is not an attachment before.
 *
 * @param key           identifies the file in later calls
 * @param mode          {@code SINGLE} or {@code MULTIPART}
 * @param url           the upload URL of a {@code SINGLE} upload; null otherwise
 * @param headers       headers the {@code SINGLE} request must carry; empty otherwise
 * @param uploadId      the id of a {@code MULTIPART} upload; null otherwise
 * @param partSizeBytes size of every part but the last of a {@code MULTIPART} upload; 0 otherwise
 * @param parts         the URL of every part of a {@code MULTIPART} upload; empty otherwise
 * @param expiresInSeconds how long the URLs stay valid
 */
public record InitiateUploadResponse(
        String key,
        String mode,
        String url,
        Map<String, String> headers,
        String uploadId,
        long partSizeBytes,
        List<UploadPartUrl> parts,
        long expiresInSeconds) {

    public static final String MODE_SINGLE = "SINGLE";
    public static final String MODE_MULTIPART = "MULTIPART";

    /** The URL for part {@code partNumber} (1-based). */
    public record UploadPartUrl(int partNumber, String url) {
    }
}
