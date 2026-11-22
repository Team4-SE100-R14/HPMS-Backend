package com.hpms.service.storage;

/** One part of a multipart upload as the browser received it back from the store: its number and ETag. */
public record UploadedPart(int partNumber, String eTag) {
}
