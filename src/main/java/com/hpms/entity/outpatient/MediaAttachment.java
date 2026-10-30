package com.hpms.entity.outpatient;

import com.hpms.entity.identity.MedicalStaff;

import jakarta.persistence.*;
import java.time.Instant;

/**
 * Paraclinical diagnostic media files (DICOM, X-Ray, Lab scans).
 */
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

    @Column(name = "uploaded_at", nullable = false)
    private Instant uploadedAt = Instant.now();

    public MediaAttachment() {
    }

    public String getAttachmentId() {
        return this.attachmentId;
    }

    public void setAttachmentId(String attachmentId) {
        this.attachmentId = attachmentId;
    }

    public ParaclinicalOrderDetail getOrderDetail() {
        return this.orderDetail;
    }

    public void setOrderDetail(ParaclinicalOrderDetail orderDetail) {
        this.orderDetail = orderDetail;
    }

    public String getOriginalFileName() {
        return this.originalFileName;
    }

    public void setOriginalFileName(String originalFileName) {
        this.originalFileName = originalFileName;
    }

    public String getStoredFileName() {
        return this.storedFileName;
    }

    public void setStoredFileName(String storedFileName) {
        this.storedFileName = storedFileName;
    }

    public String getFilePath() {
        return this.filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getMimeType() {
        return this.mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public Long getFileSizeBytes() {
        return this.fileSizeBytes;
    }

    public void setFileSizeBytes(Long fileSizeBytes) {
        this.fileSizeBytes = fileSizeBytes;
    }

    public String getSha256Hash() {
        return this.sha256Hash;
    }

    public void setSha256Hash(String sha256Hash) {
        this.sha256Hash = sha256Hash;
    }

    public MedicalStaff getUploadedByStaff() {
        return this.uploadedByStaff;
    }

    public void setUploadedByStaff(MedicalStaff uploadedByStaff) {
        this.uploadedByStaff = uploadedByStaff;
    }

    public Instant getUploadedAt() {
        return this.uploadedAt;
    }

    public void setUploadedAt(Instant uploadedAt) {
        this.uploadedAt = uploadedAt;
    }

}
