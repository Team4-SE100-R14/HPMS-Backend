package com.hpms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Where uploaded files (paraclinical result images and reports) are stored, bound from {@code app.storage.*}.
 *
 * @param type      {@code s3} (the default) or {@code fake}, an in-memory store used by tests only
 * @param bucket    S3 bucket name; required when {@code type} is {@code s3}
 * @param region    AWS region of the bucket, for example {@code ap-southeast-2}
 * @param keyPrefix first part of every object key written by this node (for example {@code dev} or {@code prod}).
 *                  There is no default on purpose: the bucket and credentials can be shared by several
 *                  environments, and the prefix is what keeps a developer's files apart from real ones. Every
 *                  read, check and delete refuses a key outside it
 * @param urlTtl    how long a signed upload or download URL stays valid
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(String type, String bucket, String region, String keyPrefix, Duration urlTtl) {
}
