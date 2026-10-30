package com.hpms.entity.paraclinical;

import lombok.*;
import com.hpms.entity.auth.MedicalStaff;
import jakarta.persistence.*;
import java.time.Instant;

/**
 * Paraclinical diagnostic media files (DICOM, X-Ray, Lab scans).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "media_attachment")
public class MediaAttachment {

    @Id
    @Column(name = "attachment_id", length = 50)
    private String attachmentId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "detail_id", nullable = false)
    private ParaclinicalOrderDetail orderDetail;

    @Column(name = "original_file_name", nullable = false)
    private String originalFileName;

    @Column(name = "stored_file_name", nullable = false)
    private String storedFileName;

    @Column(name = "file_path", nullable = false, length = 500)
    private String filePath;

    @Column(name = "mime_type", nullable = false, length = 100)
    private String mimeType;

    @Column(name = "file_size_bytes", nullable = false)
    private Long fileSizeBytes;

    @Column(name = "sha256_hash", length = 64)
    private String sha256Hash;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "uploaded_by_staff_id")
    private MedicalStaff uploadedByStaff;

    @Builder.Default
    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt = Instant.now();
}
