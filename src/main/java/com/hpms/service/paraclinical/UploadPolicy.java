package com.hpms.service.paraclinical;

import com.hpms.config.UploadLimitsProperties;
import com.hpms.enums.MediaFormat;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * The size rules of result files (CON-04): one ceiling per kind of file, one for all files of an order, and the part
 * size of a multipart upload. Read from configuration on every use, never cached in a field, so a later admin screen
 * can change them without a restart.
 */
@Component
public class UploadPolicy {

    /** S3 refuses a multipart part smaller than this, except the last one. */
    private static final long MIN_PART_BYTES = DataSize.ofMegabytes(5).toBytes();
    private static final long BYTES_PER_MEGABYTE = DataSize.ofMegabytes(1).toBytes();

    private final UploadLimitsProperties limits;

    public UploadPolicy(UploadLimitsProperties limits) {
        if (limits.partSize().toBytes() < MIN_PART_BYTES) {
            throw new IllegalStateException("PARACLINICAL_PART_SIZE must be at least 5MB: S3 refuses smaller parts");
        }
        this.limits = limits;
    }

    /** Largest file of this format. */
    public long maxBytes(MediaFormat format) {
        return (format.isDicom() ? limits.dicomMax() : limits.documentMax()).toBytes();
    }

    /** Largest total of all files of one order. */
    public long orderMaxBytes() {
        return limits.orderMax().toBytes();
    }

    /** Size of one part of a multipart upload; a file this size or smaller is sent in one request. */
    public long partSizeBytes() {
        return limits.partSize().toBytes();
    }

    /** A size in megabytes for a message, without a trailing {@code .0} ({@code 10}, {@code 0.5}). */
    public static String megabytes(long bytes) {
        return BigDecimal.valueOf(bytes).divide(BigDecimal.valueOf(BYTES_PER_MEGABYTE), 1, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString();
    }
}
