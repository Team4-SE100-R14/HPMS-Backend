package com.hpms.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * Size ceilings of paraclinical result files (CON-04, NFR-STO-01), bound from {@code app.paraclinical.upload.*}.
 * They are read on every upload request, so moving them to an administrator screen later (US-03.6) only changes
 * where the values come from.
 *
 * @param documentMax largest PDF, JPEG or PNG file
 * @param dicomMax    largest DICOM key-image
 * @param orderMax    largest total of all files of one paraclinical order
 * @param partSize    size of one part of a multipart upload (S3 requires at least 5 MB for every part but the last);
 *                    a file up to this size is sent in one request
 */
@ConfigurationProperties(prefix = "app.paraclinical.upload")
public record UploadLimitsProperties(DataSize documentMax, DataSize dicomMax, DataSize orderMax, DataSize partSize) {
}
