package com.hpms.service.paraclinical;

import com.hpms.config.UploadLimitsProperties;
import com.hpms.enums.MediaFormat;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UploadPolicyTest {

    private static UploadPolicy policy(DataSize partSize) {
        return new UploadPolicy(new UploadLimitsProperties(
                DataSize.ofMegabytes(10), DataSize.ofMegabytes(100), DataSize.ofMegabytes(250), partSize));
    }

    @Test
    @DisplayName("Documents and images should get the document ceiling and DICOM the larger one")
    void ceilings() {
        UploadPolicy policy = policy(DataSize.ofMegabytes(10));

        assertThat(policy.maxBytes(MediaFormat.PDF)).isEqualTo(10L * 1024 * 1024);
        assertThat(policy.maxBytes(MediaFormat.JPEG)).isEqualTo(10L * 1024 * 1024);
        assertThat(policy.maxBytes(MediaFormat.PNG)).isEqualTo(10L * 1024 * 1024);
        assertThat(policy.maxBytes(MediaFormat.DICOM)).isEqualTo(100L * 1024 * 1024);
        assertThat(policy.orderMaxBytes()).isEqualTo(250L * 1024 * 1024);
        assertThat(policy.partSizeBytes()).isEqualTo(10L * 1024 * 1024);
    }

    @Test
    @DisplayName("A part size below the 5 MB S3 minimum should stop the application from starting")
    void partSizeBelowS3Minimum() {
        assertThatThrownBy(() -> policy(DataSize.ofMegabytes(4))).isInstanceOf(IllegalStateException.class);
        assertThat(policy(DataSize.ofMegabytes(5)).partSizeBytes()).isEqualTo(5L * 1024 * 1024);
    }

    @Test
    @DisplayName("Sizes in messages should drop a trailing .0 and keep one decimal")
    void megabytes() {
        assertThat(UploadPolicy.megabytes(10L * 1024 * 1024)).isEqualTo("10");
        assertThat(UploadPolicy.megabytes(100L * 1024 * 1024)).isEqualTo("100");
        assertThat(UploadPolicy.megabytes(512L * 1024)).isEqualTo("0.5");
    }
}
