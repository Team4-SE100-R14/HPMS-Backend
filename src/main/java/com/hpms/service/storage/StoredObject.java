package com.hpms.service.storage;

/** What the object store reports about a stored object. */
public record StoredObject(long sizeBytes, String contentType) {
}
