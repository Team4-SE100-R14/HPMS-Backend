package com.hpms.service.paraclinical;

import com.hpms.dto.request.paraclinical.AbortUploadRequest;
import com.hpms.dto.request.paraclinical.CompleteUploadRequest;
import com.hpms.dto.request.paraclinical.InitiateUploadRequest;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.paraclinical.InitiateUploadResponse;
import com.hpms.dto.response.paraclinical.MediaAttachmentResponse;

/**
 * Files attached to a result (UC-CLS-03, REQ-PARAC-04). The browser sends file bytes straight to the object store
 * through signed URLs; this service only signs them and later checks what arrived, in three steps: <b>initiate</b>
 * (the file is announced and refused early when its type or size is wrong), the browser's upload, then <b>complete</b>
 * (the stored object is verified and only then becomes an attachment, or is deleted).
 *
 * <p>Only the technician who took the service line may attach or remove files, and only while it is in progress.
 */
public interface ParaclinicalAttachmentService {

    /** Checks the announced file against the rules and signs the URL(s) to send it with. Stores nothing yet. */
    InitiateUploadResponse initiate(String detailId, InitiateUploadRequest request, String actorUserId);

    /**
     * Verifies the uploaded object (it exists, has an allowed size, and its first bytes match an allowed format and
     * the declared type) and records it as an attachment of the line. A file that fails is deleted from the store.
     */
    MediaAttachmentResponse complete(String detailId, CompleteUploadRequest request, String actorUserId);

    /** Discards a multipart upload the browser gave up on. */
    void abort(String detailId, AbortUploadRequest request, String actorUserId);

    /** Removes an attachment (row and stored object) while the line is still in progress. */
    void delete(String detailId, String attachmentId, String actorUserId);

    /** A short-lived URL to view an attachment; for technicians and for the examining doctor. */
    AttachmentDownloadResponse downloadUrl(String attachmentId, String actorUserId);
}
