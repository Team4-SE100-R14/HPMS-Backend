package com.hpms.service.paraclinical.impl;

import com.hpms.config.StorageProperties;
import com.hpms.dto.request.paraclinical.AbortUploadRequest;
import com.hpms.dto.request.paraclinical.CompleteUploadRequest;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.repository.auth.MedicalStaffRepository;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderRepository;
import com.hpms.service.encounter.EncounterAccessPolicy;
import com.hpms.service.paraclinical.ParaclinicalAccessPolicy;
import com.hpms.service.paraclinical.UploadPolicy;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.storage.ObjectKeyPolicy;
import com.hpms.service.storage.ObjectStorage;
import com.hpms.service.storage.StoredObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Attachment completion, abort, and deletion safety tests (IN-01, IN-03, IN-04). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ParaclinicalAttachmentServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-12-20T09:00:00Z");
    private static final String USER_ID = "usr_tech";
    private static final String STAFF_ID = "NV-TECH-1";
    private static final String DETAIL_ID = "CLSD-26-0001";
    private static final String KEY = "prod/paraclinical/" + DETAIL_ID + "/file.png";

    @Mock private ObjectStorage storage;
    @Mock private ObjectKeyPolicy keyPolicy;
    @Mock private UploadPolicy uploadPolicy;
    @Mock private ResultWorkGuard guard;
    @Mock private ParaclinicalOrderRepository orderRepository;
    @Mock private MediaAttachmentRepository attachmentRepository;
    @Mock private MedicalStaffRepository medicalStaffRepository;
    @Mock private ParaclinicalAccessPolicy accessPolicy;
    @Mock private EncounterAccessPolicy encounterPolicy;
    @Mock private AccountAuditRecorder audit;
    @Mock private PlatformTransactionManager transactionManager;

    private ParaclinicalAttachmentServiceImpl service;
    private ParaclinicalOrderDetail detail;

    @BeforeEach
    void setUp() {
        when(transactionManager.getTransaction(any())).thenAnswer(call -> new SimpleTransactionStatus());
        StorageProperties props = new StorageProperties("s3", "ap-southeast-2", "bucket", "prod", Duration.ofMinutes(5));
        service = new ParaclinicalAttachmentServiceImpl(
                storage, keyPolicy, uploadPolicy, props, guard, orderRepository, attachmentRepository,
                medicalStaffRepository, accessPolicy, encounterPolicy, audit, Clock.fixed(NOW, ZoneOffset.UTC),
                transactionManager);
        detail = ParaclinicalOrderDetail.builder()
                .detailId(DETAIL_ID)
                .order(ParaclinicalOrder.builder().orderId("CLS-26-0001").build())
                .technician(MedicalStaff.builder().staffId(STAFF_ID).build())
                .detailStatus("PROCESSING")
                .build();
        when(accessPolicy.technicianStaffId(USER_ID)).thenReturn(Optional.of(STAFF_ID));
        when(keyPolicy.owns(KEY, "paraclinical", DETAIL_ID)).thenReturn(true);
        when(guard.authorize(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new ResultWorkGuard.Authorized(STAFF_ID, detail));
        when(guard.authorizeAssignedTechnician(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new ResultWorkGuard.Authorized(STAFF_ID, detail));
    }

    @Test
    @DisplayName("A late verify() failure does not delete an object key that another request already attached (IN-01)")
    void lateVerifyFailureDoesNotDeleteAlreadyAttachedObject() {
        when(attachmentRepository.findByFilePath(KEY)).thenReturn(Optional.empty());
        // First pre-check sees unattached; by the time verify() throws, another request attached KEY in DB.
        when(attachmentRepository.existsByFilePath(KEY)).thenReturn(false, true);
        when(storage.stat(KEY)).thenReturn(Optional.of(new StoredObject(68L, "image/png")));
        when(storage.readHead(anyString(), anyInt())).thenThrow(new IllegalStateException("transient S3 read error"));

        assertThatThrownBy(() -> service.complete(DETAIL_ID,
                new CompleteUploadRequest(KEY, "scan.png", null, null), USER_ID))
                .isInstanceOf(IllegalStateException.class);

        verify(storage, never()).delete(KEY);
    }

    @Test
    @DisplayName("Aborting an unattached multipart upload succeeds even after the detail leaves PROCESSING (IN-03)")
    void abortAllowedAfterDetailCompletedWhenKeyUnattached() {
        detail.setDetailStatus("COMPLETED");
        when(attachmentRepository.existsByFilePath(KEY)).thenReturn(false);

        service.abort(DETAIL_ID, new AbortUploadRequest(KEY, "upload-123"), USER_ID);

        verify(guard).authorizeAssignedTechnician(anyString(), anyString(), anyString(), anyString());
        verify(storage).abortMultipartUpload(KEY, "upload-123");
    }

    @Test
    @DisplayName("Storage failure during delete fails the request BEFORE removing the DB attachment row (IN-04)")
    void storageFailureOnDeletePreservesDbRow() {
        MediaAttachment attachment = MediaAttachment.builder()
                .attachmentId("ATT-1")
                .orderDetail(detail)
                .filePath(KEY)
                .build();
        when(attachmentRepository.findById("ATT-1")).thenReturn(Optional.of(attachment));
        doThrow(new IllegalStateException("S3 503")).when(storage).delete(KEY);

        assertThatThrownBy(() -> service.delete(DETAIL_ID, "ATT-1", USER_ID))
                .isInstanceOf(IllegalStateException.class);

        verify(attachmentRepository, never()).delete(any());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }
}
