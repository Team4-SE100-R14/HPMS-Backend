package com.hpms.support;

import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.StoredObject;
import com.hpms.service.storage.UploadedPart;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * An in-memory {@link ObjectStorage} for tests, so no test needs AWS. The browser's upload to a signed URL is
 * simulated by {@link #upload}: it stages bytes under a key, and a single upload or the completion of a multipart
 * upload then makes them an object, as S3 would.
 */
public class FakeObjectStorage implements ObjectStorage {

    private record Stored(byte[] bytes, String contentType) {
    }

    private final Map<String, Stored> objects = new ConcurrentHashMap<>();
    private final Map<String, Stored> staged = new ConcurrentHashMap<>();
    private final Map<String, String> openUploads = new ConcurrentHashMap<>();
    private final Set<String> deleted = ConcurrentHashMap.newKeySet();
    private volatile boolean unavailable;

    /** The browser sends {@code bytes} to the signed URL of {@code key}. */
    public void upload(String key, byte[] bytes, String contentType) {
        staged.put(key, new Stored(bytes, contentType));
    }

    /** A single (non multipart) upload lands in the store at once. */
    public void putObject(String key, byte[] bytes, String contentType) {
        objects.put(key, new Stored(bytes, contentType));
    }

    public boolean exists(String key) {
        return objects.containsKey(key);
    }

    public Set<String> keys() {
        return Set.copyOf(objects.keySet());
    }

    public Set<String> deletedKeys() {
        return Set.copyOf(deleted);
    }

    public Set<String> openUploadIds() {
        return Set.copyOf(openUploads.keySet());
    }

    /** Makes every call fail like an unreachable store. */
    public void setUnavailable(boolean unavailable) {
        this.unavailable = unavailable;
    }

    public void reset() {
        objects.clear();
        staged.clear();
        openUploads.clear();
        deleted.clear();
        unavailable = false;
    }

    @Override
    public String presignSingleUpload(String key, String contentType, long sizeBytes) {
        check();
        return "https://fake-storage.test/" + key + "?op=put&type=" + contentType + "&size=" + sizeBytes;
    }

    @Override
    public String initiateMultipartUpload(String key, String contentType) {
        check();
        String uploadId = "upload-" + UUID.randomUUID();
        openUploads.put(uploadId, key);
        return uploadId;
    }

    @Override
    public String presignPart(String key, String uploadId, int partNumber) {
        check();
        return "https://fake-storage.test/" + key + "?uploadId=" + uploadId + "&partNumber=" + partNumber;
    }

    @Override
    public void completeMultipartUpload(String key, String uploadId, List<UploadedPart> parts) {
        check();
        if (objects.containsKey(key)) {
            // already joined: a retry of a completion whose answer was lost
            return;
        }
        Stored assembled = staged.remove(key);
        if (!key.equals(openUploads.get(uploadId)) || assembled == null || parts.isEmpty()) {
            // S3 refuses a completion whose upload or parts it does not know
            throw new AppException(SystemErrorCode.STORAGE_UNAVAILABLE);
        }
        openUploads.remove(uploadId);
        objects.put(key, assembled);
    }

    @Override
    public void abortMultipartUpload(String key, String uploadId) {
        check();
        openUploads.remove(uploadId);
        staged.remove(key);
    }

    @Override
    public Optional<StoredObject> stat(String key) {
        check();
        Stored stored = objects.get(key);
        return stored == null ? Optional.empty() : Optional.of(new StoredObject(stored.bytes().length, stored.contentType()));
    }

    @Override
    public byte[] readHead(String key, int length) {
        check();
        byte[] bytes = require(key).bytes();
        return Arrays.copyOf(bytes, Math.min(length, bytes.length));
    }

    @Override
    public String sha256(String key) {
        check();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(require(key).bytes()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void delete(String key) {
        check();
        objects.remove(key);
        deleted.add(key);
    }

    @Override
    public String presignDownload(String key, String fileName, String contentType) {
        check();
        return "https://fake-storage.test/" + key + "?op=get&name=" + new String(fileName.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private Stored require(String key) {
        Stored stored = objects.get(key);
        if (stored == null) {
            throw new AppException(SystemErrorCode.STORAGE_UNAVAILABLE);
        }
        return stored;
    }

    private void check() {
        if (unavailable) {
            throw new AppException(SystemErrorCode.STORAGE_UNAVAILABLE);
        }
    }
}
