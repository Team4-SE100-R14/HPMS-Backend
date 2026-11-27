package com.hpms.service.patient.impl;

import com.hpms.config.StorageProperties;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultDetailResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultSummaryResponse;
import com.hpms.entity.auth.MedicalStaff;
import com.hpms.entity.consultation.ClinicalEncounter;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.entity.paraclinical.ParaclinicalService;
import com.hpms.entity.patient.Patient;
import com.hpms.exception.AppException;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import com.hpms.repository.paraclinical.PatientResultRow;
import com.hpms.repository.patient.PatientRepository;
import com.hpms.service.patient.PortalPatientResolver;
import com.hpms.service.security.audit.AccountAuditRecorder;
import com.hpms.service.storage.ObjectStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PatientParaclinicalPortalServiceImplTest {

    private static final String DETAIL = "CTCLS-26-0001";

    @Mock private PatientRepository patientRepository;
    @Mock private ParaclinicalOrderDetailRepository detailRepository;
    @Mock private MediaAttachmentRepository attachmentRepository;
    @Mock private ObjectStorage storage;
    @Mock private AccountAuditRecorder audit;

    private PatientParaclinicalPortalServiceImpl service;
    private Patient patient;
    private ParaclinicalOrder order;
    private ParaclinicalOrderDetail detail;

    @BeforeEach
    void setUp() {
        patient = Patient.builder().patientId("BN-26-0001").fullName("Nguyễn Văn An").build();
        when(patientRepository.findByUser_UserId("usr_patient")).thenReturn(Optional.of(patient));

        ClinicalEncounter encounter = ClinicalEncounter.builder().encounterId("PK-26-0128").patient(patient).build();
        order = ParaclinicalOrder.builder().orderId("CLS-26-0001").encounter(encounter)
                .orderedBy(MedicalStaff.builder().staffId("NV-1").fullName("Phan Huỳnh Hùng").build())
                .overallStatus("COMPLETED").acknowledgedAt(Instant.parse("2026-09-28T05:00:00Z")).build();
        detail = ParaclinicalOrderDetail.builder().detailId(DETAIL).order(order).serviceType("IMAGING")
                .service(ParaclinicalService.builder().serviceCode("CDHA-XQ-NGUC").serviceName("X-Quang ngực thẳng")
                        .serviceType("IMAGING").build())
                .qualitativeConclusion("Phổi không thấy tổn thương").detailStatus("COMPLETED")
                .completedTime(Instant.parse("2026-09-28T03:45:00Z")).build();
        when(detailRepository.findWithOrderAndPatientById(DETAIL)).thenReturn(Optional.of(detail));

        service = new PatientParaclinicalPortalServiceImpl(new PortalPatientResolver(patientRepository, audit),
                detailRepository, attachmentRepository, storage,
                new StorageProperties("s3", "bucket", "ap-southeast-2", "dev/", Duration.ofMinutes(5)), audit);
    }

    private static void assertRefusedWith(Runnable call, String code) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(AppException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    private MediaAttachment file(String id, String name, String mime) {
        return MediaAttachment.builder().attachmentId(id).orderDetail(detail).originalFileName(name)
                .storedFileName("stored-" + id).filePath("dev/clinical/" + id).mimeType(mime).fileSizeBytes(20480L)
                .build();
    }

    // ---------------- the list ----------------

    @Test
    @DisplayName("The list has the results of the account's patient, each service line with its order, dated by "
            + "the hospital's day")
    void list() {
        when(detailRepository.findPublishedByPatient(eq("BN-26-0001"), eq("COMPLETED"), any())).thenReturn(
                new PageImpl<>(List.of(
                        new PatientResultRow(DETAIL, "CLS-26-0001", "X-Quang ngực thẳng", "IMAGING",
                                Instant.parse("2026-09-28T18:30:00Z"), "PK-26-0128", 1),
                        new PatientResultRow("CTCLS-26-0002", "CLS-26-0001", "Công thức máu", "LABORATORY",
                                Instant.parse("2026-09-28T03:00:00Z"), "PK-26-0128", 0)),
                        PageRequest.of(0, 10), 2));

        Page<PatientParaclinicalResultSummaryResponse> page = service.listPublishedResults("usr_patient", null, PageRequest.of(0, 10));

        assertThat(page.getTotalElements()).isEqualTo(2);
        PatientParaclinicalResultSummaryResponse first = page.getContent().get(0);
        assertThat(first.detailId()).isEqualTo(DETAIL);
        assertThat(first.orderId()).isEqualTo("CLS-26-0001");
        assertThat(first.serviceName()).isEqualTo("X-Quang ngực thẳng");
        assertThat(first.serviceType()).isEqualTo("IMAGING");
        // 18:30 UTC is already the next day in Vietnam
        assertThat(first.completedAt()).isEqualTo(LocalDate.of(2026, 9, 29));
        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(first.encounterId()).isEqualTo("PK-26-0128");
        assertThat(first.attachmentCount()).isEqualTo(1);
        // two lines of one order share the order's code and each keeps its own
        assertThat(page.getContent()).extracting(PatientParaclinicalResultSummaryResponse::orderId)
                .containsExactly("CLS-26-0001", "CLS-26-0001");
        assertThat(page.getContent()).extracting(PatientParaclinicalResultSummaryResponse::detailId)
                .containsExactly(DETAIL, "CTCLS-26-0002");

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq("BN-26-0001"), diff.capture());
        assertThat(diff.getValue()).contains("paraclinical-results", "count");
    }

    @Test
    @DisplayName("A patient with no published result gets an empty page")
    void emptyList() {
        when(detailRepository.findPublishedByPatient(any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        assertThat(service.listPublishedResults("usr_patient", null, PageRequest.of(0, 10)).getContent()).isEmpty();
    }

    @Test
    @DisplayName("Asking for another patient's list is PAT_013 and an account with no patient is PAT_014, "
            + "before anything is read")
    void listRefusals() {
        assertRefusedWith(() -> service.listPublishedResults("usr_patient", "BN-26-0002", PageRequest.of(0, 10)), "PAT_013");
        assertRefusedWith(() -> service.listPublishedResults("usr_orphan", null, PageRequest.of(0, 10)), "PAT_014");

        verifyNoInteractions(detailRepository);
    }

    // ---------------- the detail ----------------

    @Test
    @DisplayName("The detail has the service, the order, the visit, the doctor, the conclusion and the files "
            + "described by name, type and size")
    void detail() {
        when(attachmentRepository.findByDetailIds(List.of(DETAIL))).thenReturn(List.of(
                file("att_01", "dien-tam-do.png", "image/png")));

        PatientParaclinicalResultDetailResponse result = service.getPublishedResult("usr_patient", null, DETAIL);

        assertThat(result.detailId()).isEqualTo(DETAIL);
        assertThat(result.orderId()).isEqualTo("CLS-26-0001");
        assertThat(result.serviceName()).isEqualTo("X-Quang ngực thẳng");
        assertThat(result.serviceType()).isEqualTo("IMAGING");
        assertThat(result.completedAt()).isEqualTo(Instant.parse("2026-09-28T03:45:00Z"));
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.encounterId()).isEqualTo("PK-26-0128");
        assertThat(result.orderedBy()).isEqualTo("Phan Huỳnh Hùng");
        assertThat(result.quantitativeResult()).isNull();
        assertThat(result.qualitativeConclusion()).isEqualTo("Phổi không thấy tổn thương");
        assertThat(result.attachments()).hasSize(1);
        PatientParaclinicalResultDetailResponse.Attachment attachment = result.attachments().get(0);
        assertThat(attachment.attachmentId()).isEqualTo("att_01");
        assertThat(attachment.fileName()).isEqualTo("dien-tam-do.png");
        assertThat(attachment.mimeType()).isEqualTo("image/png");
        assertThat(attachment.sizeBytes()).isEqualTo(20480L);
    }

    @Test
    @DisplayName("A laboratory result shows its numbers, and a result with no file has an empty list of files")
    void laboratoryResult() {
        detail.setServiceType("LABORATORY");
        detail.setQuantitativeResult("5.4 mmol/L");
        when(attachmentRepository.findByDetailIds(List.of(DETAIL))).thenReturn(List.of());

        PatientParaclinicalResultDetailResponse result = service.getPublishedResult("usr_patient", null, DETAIL);

        assertThat(result.quantitativeResult()).isEqualTo("5.4 mmol/L");
        assertThat(result.attachments()).isEmpty();
    }

    @Test
    @DisplayName("A result with no doctor on record has null for the doctor, not an error")
    void noDoctor() {
        order.setOrderedBy(null);
        when(attachmentRepository.findByDetailIds(List.of(DETAIL))).thenReturn(List.of());

        assertThat(service.getPublishedResult("usr_patient", null, DETAIL).orderedBy()).isNull();
    }

    @Test
    @DisplayName("Opening a result is recorded in the audit by its id, with the count of files and no clinical text")
    void detailIsAudited() {
        when(attachmentRepository.findByDetailIds(List.of(DETAIL))).thenReturn(List.of());

        service.getPublishedResult("usr_patient", null, DETAIL);

        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq(DETAIL), diff.capture());
        assertThat(diff.getValue()).contains("paraclinical-result", "attachmentCount")
                .doesNotContain("Phổi", "tổn thương");
    }

    // ---------------- who may see a result ----------------

    @Test
    @DisplayName("A result of another patient is PAT_016 like one that does not exist, and the attempt is audited")
    void resultOfAnotherPatient() {
        order.getEncounter().setPatient(Patient.builder().patientId("BN-26-0002").build());

        assertRefusedWith(() -> service.getPublishedResult("usr_patient", null, DETAIL), "PAT_016");

        verify(audit).recordRefusal(eq("usr_patient"), eq("VIEW"), eq("patient.portal"), eq(DETAIL), anyString());
        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
        verifyNoInteractions(attachmentRepository);
    }

    @Test
    @DisplayName("A result that does not exist is PAT_016")
    void unknownResult() {
        assertRefusedWith(() -> service.getPublishedResult("usr_patient", null, "CTCLS-26-9999"), "PAT_016");

        verify(audit, never()).record(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A result the doctor has not confirmed yet is PAT_016 and nothing of it is read")
    void notConfirmedByTheDoctor() {
        order.setAcknowledgedAt(null);

        assertRefusedWith(() -> service.getPublishedResult("usr_patient", null, DETAIL), "PAT_016");

        verifyNoInteractions(attachmentRepository);
    }

    @Test
    @DisplayName("A service line that is not completed is PAT_016")
    void notCompleted() {
        for (String status : List.of("PENDING", "PROCESSING")) {
            detail.setDetailStatus(status);

            assertRefusedWith(() -> service.getPublishedResult("usr_patient", null, DETAIL), "PAT_016");
        }
    }

    // ---------------- the URL of a file ----------------

    @Test
    @DisplayName("The URL of an image is signed for the stored key, the original name and the type, and the response "
            + "says how long it lasts")
    void downloadUrl() {
        when(attachmentRepository.findByIdForDownload("att_01"))
                .thenReturn(Optional.of(file("att_01", "dien-tam-do.png", "image/png")));
        when(storage.presignDownload("dev/clinical/att_01", "dien-tam-do.png", "image/png"))
                .thenReturn("https://bucket.s3.amazonaws.com/dev/clinical/att_01?X-Amz-Signature=abc");

        AttachmentDownloadResponse response = service.downloadUrl("usr_patient", null, DETAIL, "att_01");

        assertThat(response.url()).isEqualTo("https://bucket.s3.amazonaws.com/dev/clinical/att_01?X-Amz-Signature=abc");
        assertThat(response.fileName()).isEqualTo("dien-tam-do.png");
        assertThat(response.mimeType()).isEqualTo("image/png");
        assertThat(response.expiresInSeconds()).isEqualTo(300);
    }

    @Test
    @DisplayName("The access to a file is recorded before the URL is signed, by the file's id and the result's id")
    void downloadIsAuditedFirst() {
        when(attachmentRepository.findByIdForDownload("att_01"))
                .thenReturn(Optional.of(file("att_01", "dien-tam-do.png", "image/png")));

        service.downloadUrl("usr_patient", null, DETAIL, "att_01");

        InOrder inOrder = inOrder(audit, storage);
        ArgumentCaptor<String> diff = ArgumentCaptor.forClass(String.class);
        inOrder.verify(audit).record(eq("usr_patient"), eq("VIEW"), eq("media_attachment"), eq("att_01"),
                diff.capture());
        inOrder.verify(storage).presignDownload(anyString(), anyString(), anyString());
        assertThat(diff.getValue()).contains(DETAIL).doesNotContain("dev/clinical");
    }

    @Test
    @DisplayName("A file that is not one of the result's files is PAT_016 and no URL is signed")
    void fileOfAnotherResult() {
        ParaclinicalOrderDetail other = ParaclinicalOrderDetail.builder().detailId("CTCLS-26-0002").order(order)
                .build();
        MediaAttachment foreign = file("att_99", "khac.pdf", "application/pdf");
        foreign.setOrderDetail(other);
        when(attachmentRepository.findByIdForDownload("att_99")).thenReturn(Optional.of(foreign));

        assertRefusedWith(() -> service.downloadUrl("usr_patient", null, DETAIL, "att_99"), "PAT_016");
        assertRefusedWith(() -> service.downloadUrl("usr_patient", null, DETAIL, "att_404"), "PAT_016");

        verifyNoInteractions(storage);
    }

    @Test
    @DisplayName("No URL is signed for a result that is another patient's or not confirmed by the doctor")
    void downloadNeedsAPublishedResultOfTheirs() {
        order.setAcknowledgedAt(null);
        assertRefusedWith(() -> service.downloadUrl("usr_patient", null, DETAIL, "att_01"), "PAT_016");

        order.setAcknowledgedAt(Instant.now());
        order.getEncounter().setPatient(Patient.builder().patientId("BN-26-0002").build());
        assertRefusedWith(() -> service.downloadUrl("usr_patient", null, DETAIL, "att_01"), "PAT_016");

        verifyNoInteractions(storage);
        verifyNoInteractions(attachmentRepository);
    }

    @Test
    @DisplayName("Asking for another patient in the query is PAT_013 and nothing is read or signed")
    void downloadOfAnotherPatientInTheQuery() {
        assertRefusedWith(() -> service.downloadUrl("usr_patient", "BN-26-0002", DETAIL, "att_01"), "PAT_013");

        verifyNoInteractions(detailRepository);
        verifyNoInteractions(storage);
    }
}
