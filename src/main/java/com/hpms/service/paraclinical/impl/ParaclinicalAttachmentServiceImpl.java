package com.hpms.service.paraclinical.impl;

import com.hpms.config.StorageProperties;
import com.hpms.constant.AuditConstants;
import com.hpms.constant.ParaclinicalConstants;
import com.hpms.dto.request.paraclinical.AbortUploadRequest;
import com.hpms.dto.request.paraclinical.CompleteUploadRequest;
import com.hpms.dto.request.paraclinical.InitiateUploadRequest;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.paraclinical.InitiateUploadResponse;
import com.hpms.dto.response.paraclinical.MediaAttachmentResponse;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.enums.MediaFormat;
import com.hpms.exception.AppException;
import com.hpms.exception.ParaclinicalErrorCode;
import com.hpms.exception.SystemErrorCode;
import com.hpms.mapper.ParaclinicalMapper;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.common.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalAccessPolicy;
import com.hpms.service.paraclinical.ParaclinicalAttachmentService;
import com.hpms.service.paraclinical.UploadPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.storage.ObjectKeyPolicy;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.StoredObject;
import com.hpms.service.storage.UploadedPart;
import com.hpms.util.AuditJson;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Talking to the object store takes time and can fail, so no database transaction is held open across it: each step
 * runs its own short transaction around the checks and the writes, and the calls to the store sit between them. What
 * a step decided is re-checked under a row lock on the order before anything is written, because the world may have
 * changed while the browser was uploading.
 */
@Service
public class ParaclinicalAttachmentServiceImpl implements ParaclinicalAttachmentService {

    private static final Logger log = LoggerFactory.getLogger(ParaclinicalAttachmentServiceImpl.class);
    private static final String HEADER_CONTENT_TYPE = "Content-Type";

    private final ObjectStorage storage;
    private final ObjectKeyPolicy keyPolicy;
    private final UploadPolicy uploadPolicy;
    private final StorageProperties storageProperties;
    private final ResultWorkGuard guard;
    private final ParaclinicalOrderRepository orderRepository;
    private final MediaAttachmentRepository attachmentRepository;
    private final MedicalStaffRepository medicalStaffRepository;
    private final ParaclinicalAccessPolicy accessPolicy;
    private final EncounterAccessPolicy encounterPolicy;
    private final AccountAuditRecorder audit;
    private final Clock clock;
    private final TransactionTemplate tx;

    public ParaclinicalAttachmentServiceImpl(ObjectStorage storage,
                                             ObjectKeyPolicy keyPolicy,
                                             UploadPolicy uploadPolicy,
                                             StorageProperties storageProperties,
                                             ResultWorkGuard guard,
                                             ParaclinicalOrderRepository orderRepository,
                                             MediaAttachmentRepository attachmentRepository,
                                             MedicalStaffRepository medicalStaffRepository,
                                             ParaclinicalAccessPolicy accessPolicy,
                                             EncounterAccessPolicy encounterPolicy,
                                             AccountAuditRecorder audit,
                                             Clock clock,
                                             PlatformTransactionManager transactionManager) {
        this.storage = storage;
        this.keyPolicy = keyPolicy;
        this.uploadPolicy = uploadPolicy;
        this.storageProperties = storageProperties;
        this.guard = guard;
        this.orderRepository = orderRepository;
        this.attachmentRepository = attachmentRepository;
        this.medicalStaffRepository = medicalStaffRepository;
        this.accessPolicy = accessPolicy;
        this.encounterPolicy = encounterPolicy;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    // ------------------------------------------------------------------
    // Initiate
    // ------------------------------------------------------------------

    @Override
    public InitiateUploadResponse initiate(String detailId, InitiateUploadRequest request, String actorUserId) {
        long size = request.sizeBytes();
        MediaFormat format = tx.execute(status -> {
            ResultWorkGuard.Authorized who = guard.authorize(
                    detailId, actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDIA_ATTACHMENT);
            MediaFormat declared = declaredFormat(request.fileName(), request.contentType());
            checkQuota(who.detail(), declared, size);
            return declared;
        });

        String key = keyPolicy.newKey(ParaclinicalConstants.MEDIA_AREA, detailId, format.storageExtension());
        long expiresIn = storageProperties.urlTtl().toSeconds();
        long partSize = uploadPolicy.partSizeBytes();
        if (size <= partSize) {
            return new InitiateUploadResponse(key, InitiateUploadResponse.MODE_SINGLE,
                    storage.presignSingleUpload(key, format.mimeType(), size),
                    Map.of(HEADER_CONTENT_TYPE, format.mimeType()), null, 0, List.of(), expiresIn);
        }

        String uploadId = storage.initiateMultipartUpload(key, format.mimeType());
        try {
            int partCount = Math.toIntExact((size + partSize - 1) / partSize);
            List<InitiateUploadResponse.UploadPartUrl> parts = new ArrayList<>();
            for (int number = 1; number <= partCount; number++) {
                parts.add(new InitiateUploadResponse.UploadPartUrl(number, storage.presignPart(key, uploadId, number)));
            }
            return new InitiateUploadResponse(key, InitiateUploadResponse.MODE_MULTIPART, null, Map.of(), uploadId,
                    partSize, parts, expiresIn);
        } catch (RuntimeException e) {
            abortQuietly(key, uploadId);
            throw e;
        }
    }

    // ------------------------------------------------------------------
    // Complete
    // ------------------------------------------------------------------

    @Override
    public Idempotent<MediaAttachmentResponse> complete(String detailId, CompleteUploadRequest request,
                                                        String actorUserId) {
        String key = request.key().strip();
        String uploadId = request.uploadId() == null || request.uploadId().isBlank() ? null : request.uploadId().strip();

        Optional<MediaAttachmentResponse> replay = tx.execute(status -> {
            // the same completion again from the technician who made it: nothing to do, the file is attached
            Optional<MediaAttachmentResponse> already = attachedBy(detailId, key, actorUserId);
            if (already.isPresent()) {
                return already;
            }
            guard.authorize(detailId, actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDIA_ATTACHMENT);
            // the key must be one this node issued for this very service line: a client never names a location
            if (!keyPolicy.owns(key, ParaclinicalConstants.MEDIA_AREA, detailId)) {
                throw new AppException(ParaclinicalErrorCode.FILE_KEY_INVALID);
            }
            if (attachmentRepository.existsByFilePath(key)) {
                throw new AppException(ParaclinicalErrorCode.FILE_ALREADY_ATTACHED);
            }
            return Optional.<MediaAttachmentResponse>empty();
        });
        if (replay.isPresent()) {
            return Idempotent.replay(replay.get());
        }

        if (uploadId != null) {
            storage.completeMultipartUpload(key, uploadId, orderedParts(request));
        }
        StoredObject stored = storage.stat(key)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.FILE_NOT_UPLOADED));

        Verified verified;
        try {
            verified = verify(key, stored);
        } catch (RuntimeException rejected) {
            // a file that fails the checks must not stay in the bucket, unless another request already attached it
            deleteIfUnattached(key);
            throw rejected;
        }

        try {
            return tx.execute(status -> {
                // the order lock serialises everything that changes this order's lines and files
                orderRepository.findByDetailIdForUpdate(detailId)
                        .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
                Optional<MediaAttachmentResponse> recordedMeanwhile = attachedBy(detailId, key, actorUserId);
                if (recordedMeanwhile.isPresent()) {
                    return Idempotent.<MediaAttachmentResponse>replay(recordedMeanwhile.get());
                }
                ResultWorkGuard.Authorized who = guard.authorize(
                        detailId, actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDIA_ATTACHMENT);
                if (attachmentRepository.existsByFilePath(key)) {
                    throw new AppException(ParaclinicalErrorCode.FILE_ALREADY_ATTACHED);
                }
                checkQuota(who.detail(), verified.format(), stored.sizeBytes());

                MediaAttachment saved = attachmentRepository.save(MediaAttachment.builder()
                        .attachmentId(ParaclinicalConstants.ATTACHMENT_ID_PREFIX + UUID.randomUUID())
                        .orderDetail(who.detail())
                        .originalFileName(sanitiseFileName(request.originalFileName()))
                        .storedFileName(key.substring(key.lastIndexOf('/') + 1))
                        .filePath(key)
                        .mimeType(verified.format().mimeType())
                        .fileSizeBytes(stored.sizeBytes())
                        .sha256Hash(verified.sha256())
                        .uploadedByStaff(medicalStaffRepository.getReferenceById(who.staffId()))
                        .uploadedAt(clock.instant())
                        .build());

                // never the file name: it can carry a patient's name
                audit.record(actorUserId, AuditConstants.ACTION_ADD, AuditConstants.ENTITY_MEDIA_ATTACHMENT,
                        saved.getAttachmentId(),
                        AuditJson.object()
                                .put("detailId", detailId)
                                .put("mimeType", saved.getMimeType())
                                .put("sizeBytes", String.valueOf(saved.getFileSizeBytes()))
                                .put("sha256", saved.getSha256Hash())
                                .build());
                return Idempotent.fresh(ParaclinicalMapper.toAttachment(saved));
            });
        } catch (RuntimeException notRecorded) {
            // the object is removed only when no attachment points at it: a refusal because the key is attached
            // already (or a late failure after another request attached it) must not delete the stored file
            if (!isAlreadyAttached(notRecorded)) {
                deleteIfUnattached(key);
            }
            throw notRecorded;
        }
    }

    /** The attachment under this key when this technician attached it to this very line; empty otherwise. */
    private Optional<MediaAttachmentResponse> attachedBy(String detailId, String key, String actorUserId) {
        String staffId = accessPolicy.technicianStaffId(actorUserId).orElse(null);
        if (staffId == null) {
            return Optional.empty();
        }
        return attachmentRepository.findByFilePath(key)
                .filter(found -> found.getOrderDetail().getDetailId().equals(detailId))
                .filter(found -> found.getUploadedByStaff() != null
                        && staffId.equals(found.getUploadedByStaff().getStaffId()))
                .map(ParaclinicalMapper::toAttachment);
    }

    private static boolean isAlreadyAttached(RuntimeException failure) {
        return failure instanceof AppException app
                && ParaclinicalErrorCode.FILE_ALREADY_ATTACHED.code().equals(app.getCode());
    }

    /** What the checks found out about an uploaded object. */
    private record Verified(MediaFormat format, String sha256) {
    }

    /**
     * The object must be non-empty, be of an allowed format by its first bytes, be the format the browser declared
     * (the type is stored with the object), and fit the ceiling of that format. Only then is the whole object read to
     * fingerprint it, so an oversized or foreign file is never read to the end.
     */
    private Verified verify(String key, StoredObject stored) {
        if (stored.sizeBytes() <= 0) {
            throw new AppException(ParaclinicalErrorCode.FILE_NOT_UPLOADED);
        }
        MediaFormat detected = MediaFormat.detect(storage.readHead(key, MediaFormat.SIGNATURE_BYTES))
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.FILE_CONTENT_MISMATCH));
        MediaFormat declared = MediaFormat.ofMimeType(stored.contentType()).orElse(null);
        if (declared != detected) {
            throw new AppException(ParaclinicalErrorCode.FILE_CONTENT_MISMATCH);
        }
        long max = uploadPolicy.maxBytes(detected);
        if (stored.sizeBytes() > max) {
            throw tooLarge(max);
        }
        return new Verified(detected, storage.sha256(key));
    }

    private static List<UploadedPart> orderedParts(CompleteUploadRequest request) {
        List<CompleteUploadRequest.UploadedPartRequest> parts = request.parts();
        if (parts == null || parts.isEmpty()) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Danh sách các phần tải lên không được để trống");
        }
        Set<Integer> numbers = new HashSet<>();
        for (CompleteUploadRequest.UploadedPartRequest part : parts) {
            if (part.partNumber() < 1 || part.partNumber() > ParaclinicalConstants.MAX_UPLOAD_PARTS
                    || !numbers.add(part.partNumber())) {
                throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Số thứ tự các phần tải lên không hợp lệ");
            }
        }
        return parts.stream()
                .sorted(Comparator.comparingInt(CompleteUploadRequest.UploadedPartRequest::partNumber))
                .map(part -> new UploadedPart(part.partNumber(), part.eTag()))
                .toList();
    }

    // ------------------------------------------------------------------
    // Abort, delete, download
    // ------------------------------------------------------------------

    @Override
    public void abort(String detailId, AbortUploadRequest request, String actorUserId) {
        String key = request.key().strip();
        boolean attached = Boolean.TRUE.equals(tx.execute(status -> {
            // Allow the assigned technician to abort an unattached upload even if the detail just completed (IN-03),
            // while still enforcing technician ownership and key scoping.
            guard.authorizeAssignedTechnician(detailId, actorUserId,
                    AuditConstants.ACTION_DELETE, AuditConstants.ENTITY_MEDIA_ATTACHMENT);
            if (!keyPolicy.owns(key, ParaclinicalConstants.MEDIA_AREA, detailId)) {
                throw new AppException(ParaclinicalErrorCode.FILE_KEY_INVALID);
            }
            return attachmentRepository.existsByFilePath(key);
        }));
        if (!attached) {
            storage.abortMultipartUpload(key, request.uploadId().strip());
        }
    }

    @Override
    public void delete(String detailId, String attachmentId, String actorUserId) {
        // Step 1: validate authorization and read the storage key without holding a write lock across S3 I/O.
        String key = tx.execute(status -> {
            guard.authorize(detailId, actorUserId, AuditConstants.ACTION_DELETE, AuditConstants.ENTITY_MEDIA_ATTACHMENT);
            MediaAttachment attachment = attachmentRepository.findById(attachmentId)
                    .filter(found -> found.getOrderDetail().getDetailId().equals(detailId))
                    .orElseThrow(() -> new AppException(ParaclinicalErrorCode.ATTACHMENT_NOT_FOUND));
            return attachment.getFilePath();
        });
        // Step 2: remove from object storage BEFORE removing the DB row so storage failures (e.g. 503) do not leave
        // orphaned objects behind a falsely successful deletion (IN-04).
        storage.delete(key);
        // Step 3: delete the DB row and record the audit entry under the order lock.
        tx.executeWithoutResult(status -> {
            orderRepository.findByDetailIdForUpdate(detailId)
                    .orElseThrow(() -> new AppException(ParaclinicalErrorCode.DETAIL_NOT_FOUND));
            guard.authorize(detailId, actorUserId, AuditConstants.ACTION_DELETE, AuditConstants.ENTITY_MEDIA_ATTACHMENT);
            attachmentRepository.findById(attachmentId)
                    .filter(found -> found.getOrderDetail().getDetailId().equals(detailId))
                    .ifPresent(attachment -> {
                        attachmentRepository.delete(attachment);
                        audit.record(actorUserId, AuditConstants.ACTION_DELETE, AuditConstants.ENTITY_MEDIA_ATTACHMENT,
                                attachmentId, AuditJson.object().put("detailId", detailId).build());
                    });
        });
    }

    @Override
    public AttachmentDownloadResponse downloadUrl(String detailId, String attachmentId, String actorUserId) {
        MediaAttachment target = tx.execute(status -> {
            // one query fetches the attachment with its detail → order → encounter chain, avoiding lazy-load round trips
            MediaAttachment attachment = attachmentRepository.findByIdForDownload(attachmentId)
                    .filter(found -> found.getOrderDetail().getDetailId().equals(detailId))
                    .orElseThrow(() -> new AppException(ParaclinicalErrorCode.ATTACHMENT_NOT_FOUND));
            ClinicalEncounter encounter = attachment.getOrderDetail().getOrder().getEncounter();
            boolean mayView = accessPolicy.technicianStaffId(actorUserId).isPresent()
                    || encounterPolicy.mayHandleParaclinical(encounterPolicy.staffIdOf(actorUserId).orElse(null), encounter);
            if (!mayView) {
                audit.recordRefusal(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_MEDIA_ATTACHMENT,
                        attachmentId, AuditJson.object().put("reason", "NOT_ALLOWED").build());
                throw new AppException(SystemErrorCode.FORBIDDEN);
            }
            audit.record(actorUserId, AuditConstants.ACTION_VIEW, AuditConstants.ENTITY_MEDIA_ATTACHMENT, attachmentId,
                    AuditJson.object().put("detailId", attachment.getOrderDetail().getDetailId()).build());
            return attachment;
        });
        String url = storage.presignDownload(target.getFilePath(), target.getOriginalFileName(), target.getMimeType());
        return new AttachmentDownloadResponse(url, target.getOriginalFileName(), target.getMimeType(),
                storageProperties.urlTtl().toSeconds());
    }

    // ------------------------------------------------------------------
    // Rules
    // ------------------------------------------------------------------

    /** The format the browser declares, which must be an allowed one and agree with the file name's extension. */
    private static MediaFormat declaredFormat(String fileName, String contentType) {
        MediaFormat format = MediaFormat.ofMimeType(contentType)
                .orElseThrow(() -> new AppException(ParaclinicalErrorCode.FILE_TYPE_NOT_SUPPORTED));
        if (!format.hasExtension(fileName)) {
            throw new AppException(ParaclinicalErrorCode.FILE_TYPE_NOT_SUPPORTED);
        }
        return format;
    }

    /** Size ceiling of the format, of the order's files together, and the number of files of the line. */
    private void checkQuota(ParaclinicalOrderDetail detail, MediaFormat format, long sizeBytes) {
        long max = uploadPolicy.maxBytes(format);
        if (sizeBytes > max) {
            throw tooLarge(max);
        }
        long orderMax = uploadPolicy.orderMaxBytes();
        long used = attachmentRepository.sumSizeByOrderId(detail.getOrder().getOrderId());
        if (used + sizeBytes > orderMax) {
            throw new AppException(ParaclinicalErrorCode.ORDER_FILES_TOO_LARGE,
                    "Tổng dung lượng các tệp của phiếu không được vượt quá " + UploadPolicy.megabytes(orderMax) + " MB");
        }
        if (attachmentRepository.countByOrderDetailDetailId(detail.getDetailId()) >= ParaclinicalConstants.MAX_FILES_PER_DETAIL) {
            throw new AppException(ParaclinicalErrorCode.TOO_MANY_FILES);
        }
    }

    private static AppException tooLarge(long maxBytes) {
        return new AppException(ParaclinicalErrorCode.FILE_TOO_LARGE,
                "Tệp vượt quá dung lượng tối đa cho phép " + UploadPolicy.megabytes(maxBytes) + " MB");
    }

    /** A name safe to show and store: no path separators or control characters, never empty, within the column. */
    static String sanitiseFileName(String fileName) {
        String cleaned = fileName.strip().replaceAll("[\\\\/\\p{Cntrl}]", "_");
        if (cleaned.length() > ParaclinicalConstants.FILE_NAME_MAX) {
            cleaned = cleaned.substring(0, ParaclinicalConstants.FILE_NAME_MAX);
        }
        return cleaned.isBlank() ? "file" : cleaned;
    }

    // ------------------------------------------------------------------
    // Clean-up that must never hide the real outcome
    // ------------------------------------------------------------------

    private void deleteIfUnattached(String key) {
        try {
            boolean attached = Boolean.TRUE.equals(tx.execute(status -> attachmentRepository.existsByFilePath(key)));
            if (attached) {
                log.info("Skipping cleanup delete for key {} because it is already attached in DB", key);
                return;
            }
        } catch (RuntimeException e) {
            // Err on the side of preserving data if we cannot verify DB state.
            log.warn("Could not verify attachment state before cleanup of key {}; keeping object", key);
            return;
        }
        deleteQuietly(key);
    }

    private void deleteQuietly(String key) {
        try {
            storage.delete(key);
        } catch (RuntimeException e) {
            log.warn("Could not delete object {} from the store; it is left unreferenced", key);
        }
    }

    private void abortQuietly(String key, String uploadId) {
        try {
            storage.abortMultipartUpload(key, uploadId);
        } catch (RuntimeException e) {
            log.warn("Could not abort upload of object {}; the store's lifecycle rule will remove its parts", key);
        }
    }
}
