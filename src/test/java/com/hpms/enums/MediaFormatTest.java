package com.hpms.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class MediaFormatTest {

    private static byte[] withPrefix(int length, byte... prefix) {
        byte[] bytes = new byte[length];
        System.arraycopy(prefix, 0, bytes, 0, prefix.length);
        return bytes;
    }

    @Test
    @DisplayName("Each allowed format should be recognised by its first bytes")
    void detectsAllowedFormats() {
        assertThat(MediaFormat.detect("%PDF-1.7".getBytes(StandardCharsets.US_ASCII))).contains(MediaFormat.PDF);
        assertThat(MediaFormat.detect(withPrefix(20, (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0)))
                .contains(MediaFormat.JPEG);
        assertThat(MediaFormat.detect(withPrefix(20, (byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G', (byte) 0x0D, (byte) 0x0A, (byte) 0x1A, (byte) 0x0A)))
                .contains(MediaFormat.PNG);
        byte[] dicom = new byte[MediaFormat.SIGNATURE_BYTES];
        System.arraycopy("DICM".getBytes(StandardCharsets.US_ASCII), 0, dicom, 128, 4);
        assertThat(MediaFormat.detect(dicom)).contains(MediaFormat.DICOM);
    }

    @Test
    @DisplayName("Programs, scripts, text and truncated or empty data should be recognised as nothing")
    void rejectsEverythingElse() {
        assertThat(MediaFormat.detect("MZ\u0090\u0000".getBytes(StandardCharsets.ISO_8859_1))).isEmpty();
        assertThat(MediaFormat.detect("#!/bin/sh\nrm -rf /".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(MediaFormat.detect("<?php system($_GET['c']); ?>".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(MediaFormat.detect(new byte[0])).isEmpty();
        assertThat(MediaFormat.detect(null)).isEmpty();
        assertThat(MediaFormat.detect(new byte[131])).isEmpty();
        // a PDF signature half way through is not a PDF
        assertThat(MediaFormat.detect(" %PDF-1.7".getBytes(StandardCharsets.US_ASCII))).isEmpty();
    }

    @Test
    @DisplayName("A MIME type should be matched ignoring case and parameters, and only the four allowed types")
    void mimeTypes() {
        assertThat(MediaFormat.ofMimeType("application/pdf")).contains(MediaFormat.PDF);
        assertThat(MediaFormat.ofMimeType("IMAGE/JPEG; charset=binary")).contains(MediaFormat.JPEG);
        assertThat(MediaFormat.ofMimeType("image/png")).contains(MediaFormat.PNG);
        assertThat(MediaFormat.ofMimeType("application/dicom")).contains(MediaFormat.DICOM);
        assertThat(MediaFormat.ofMimeType("application/octet-stream")).isEmpty();
        assertThat(MediaFormat.ofMimeType("image/svg+xml")).isEmpty();
        assertThat(MediaFormat.ofMimeType(null)).isEqualTo(Optional.empty());
    }

    @Test
    @DisplayName("A file name should be checked against the extensions of the format, ignoring case")
    void extensions() {
        assertThat(MediaFormat.JPEG.hasExtension("scan.JPG")).isTrue();
        assertThat(MediaFormat.JPEG.hasExtension("scan.jpeg")).isTrue();
        assertThat(MediaFormat.JPEG.hasExtension("scan.png")).isFalse();
        assertThat(MediaFormat.PDF.hasExtension("virus.exe")).isFalse();
        assertThat(MediaFormat.PDF.hasExtension("pdf")).isFalse();
        assertThat(MediaFormat.PDF.hasExtension(null)).isFalse();
        assertThat(MediaFormat.DICOM.isDicom()).isTrue();
        assertThat(MediaFormat.PDF.isDicom()).isFalse();
    }
}
