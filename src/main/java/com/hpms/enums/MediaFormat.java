package com.hpms.enums;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/**
 * The kinds of file a technician may attach to a result (CON-04): reports and photographs up to the document limit,
 * DICOM key-images up to the larger image limit. Anything else, executables in particular, is refused.
 *
 * <p>A file is identified by its first bytes, never by its name or the type the browser claims: renaming a program to
 * {@code .pdf} does not give it the signature of a PDF.
 */
public enum MediaFormat {
    PDF("application/pdf", false, "pdf"),
    JPEG("image/jpeg", false, "jpg", "jpeg"),
    PNG("image/png", false, "png"),
    DICOM("application/dicom", true, "dcm");

    /** How many leading bytes {@link #detect} needs: the DICOM marker sits after a 128-byte preamble. */
    public static final int SIGNATURE_BYTES = 132;

    private static final byte[] PDF_MAGIC = {'%', 'P', 'D', 'F', '-'};
    private static final byte[] JPEG_MAGIC = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] DICOM_MAGIC = {'D', 'I', 'C', 'M'};
    private static final int DICOM_MAGIC_OFFSET = 128;

    private final String mimeType;
    private final boolean dicom;
    private final String[] extensions;

    MediaFormat(String mimeType, boolean dicom, String... extensions) {
        this.mimeType = mimeType;
        this.dicom = dicom;
        this.extensions = extensions;
    }

    public String mimeType() {
        return mimeType;
    }

    public boolean isDicom() {
        return dicom;
    }

    /** The extension a stored file of this format gets. */
    public String storageExtension() {
        return extensions[0];
    }

    /** The format with this MIME type, ignoring case and parameters such as {@code ;charset=}. */
    public static Optional<MediaFormat> ofMimeType(String mimeType) {
        if (mimeType == null) {
            return Optional.empty();
        }
        String bare = mimeType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(format -> format.mimeType.equals(bare)).findFirst();
    }

    /** Whether the file name ends with an extension of this format. */
    public boolean hasExtension(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.strip().toLowerCase(Locale.ROOT);
        return Arrays.stream(extensions).anyMatch(extension -> lower.endsWith("." + extension));
    }

    /** The format a file's first bytes say it is; empty when they match none of the allowed formats. */
    public static Optional<MediaFormat> detect(byte[] head) {
        if (head == null) {
            return Optional.empty();
        }
        if (startsWith(head, 0, PDF_MAGIC)) {
            return Optional.of(PDF);
        }
        if (startsWith(head, 0, JPEG_MAGIC)) {
            return Optional.of(JPEG);
        }
        if (startsWith(head, 0, PNG_MAGIC)) {
            return Optional.of(PNG);
        }
        if (startsWith(head, DICOM_MAGIC_OFFSET, DICOM_MAGIC)) {
            return Optional.of(DICOM);
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] data, int offset, byte[] prefix) {
        if (data.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
