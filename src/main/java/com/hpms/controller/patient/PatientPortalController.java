package com.hpms.controller.patient;

import com.hpms.constant.PatientConstants;
import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.request.patient.ConfirmAvatarUploadRequest;
import com.hpms.dto.request.patient.OwnUnmaskRequest;
import com.hpms.dto.request.patient.UpdateOwnProfileRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;
import com.hpms.dto.response.patient.OwnUnmaskResponse;
import com.hpms.dto.response.patient.PatientEncounterDetailResponse;
import com.hpms.dto.response.patient.PatientEncounterSummaryResponse;
import com.hpms.dto.response.patient.PatientInpatientSummaryResponse;
import com.hpms.dto.response.patient.PatientMedicationResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultDetailResponse;
import com.hpms.dto.response.patient.PatientParaclinicalResultSummaryResponse;
import com.hpms.dto.response.patient.PatientProfileResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.patient.PatientEncounterPortalService;
import com.hpms.service.patient.PatientInpatientPortalService;
import com.hpms.service.patient.PatientMedicationPortalService;
import com.hpms.service.patient.PatientParaclinicalPortalService;
import com.hpms.service.patient.PatientPortalService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The patient portal: a patient reads their own record, read-only. The patient is the one the access token belongs
 * to; {@code patientId} is optional and, when given, must be that same patient, otherwise the request is refused.
 * Responses hold personal data, so none of them is cacheable.
 */
@RestController
@RequestMapping("/api/v1/patient")
@PreAuthorize(PatientConstants.PATIENT_ONLY)
public class PatientPortalController {

    private final PatientPortalService portalService;
    private final PatientEncounterPortalService encounterService;
    private final PatientInpatientPortalService inpatientService;
    private final PatientMedicationPortalService medicationService;
    private final PatientParaclinicalPortalService paraclinicalService;

    public PatientPortalController(PatientPortalService portalService,
                                   PatientEncounterPortalService encounterService,
                                   PatientInpatientPortalService inpatientService,
                                   PatientMedicationPortalService medicationService,
                                   PatientParaclinicalPortalService paraclinicalService) {
        this.portalService = portalService;
        this.encounterService = encounterService;
        this.inpatientService = inpatientService;
        this.medicationService = medicationService;
        this.paraclinicalService = paraclinicalService;
    }

    /**
     * Shows in full the masked values of the patient's own profile, for the "show the hidden values" button. A read,
     * but sent as a {@code POST} so that what it asks for stays out of URLs and access logs.
     */
    @PostMapping("/profile/unmask")
    public ResponseEntity<BaseResponse<OwnUnmaskResponse>> unmask(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @Valid @RequestBody OwnUnmaskRequest request) {
        OwnUnmaskResponse response = portalService.unmask(jwt.getSubject(), patientId, request.attributes());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã giải mã thông tin", response));
    }

    @GetMapping("/profile")
    public ResponseEntity<BaseResponse<PatientProfileResponse>> profile(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId) {
        PatientProfileResponse profile = portalService.profile(jwt.getSubject(), patientId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Hồ sơ sức khỏe của tôi", profile));
    }

    /** Self-service update of editable contact fields (phone, address, emergency contact). */
    @PatchMapping("/profile")
    public ResponseEntity<BaseResponse<PatientProfileResponse>> updateProfile(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @Valid @RequestBody UpdateOwnProfileRequest request) {
        PatientProfileResponse updated = portalService.updateProfile(jwt.getSubject(), patientId, request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã cập nhật thông tin cá nhân", updated));
    }

    /** Issues a short-lived signed S3 PUT URL for uploading a patient profile avatar image (<= 5 MB). */
    @PostMapping("/profile/avatar/upload-url")
    public ResponseEntity<BaseResponse<AvatarUploadInitResponse>> initAvatarUpload(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @Valid @RequestBody AvatarUploadInitRequest request) {
        AvatarUploadInitResponse init = portalService.initAvatarUpload(jwt.getSubject(), patientId, request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã tạo liên kết tải ảnh đại diện", init));
    }

    /** Confirms an uploaded avatar object in S3 and attaches it to the patient's profile. */
    @PostMapping("/profile/avatar/confirm")
    public ResponseEntity<BaseResponse<PatientProfileResponse>> confirmAvatarUpload(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @Valid @RequestBody ConfirmAvatarUploadRequest request) {
        PatientProfileResponse updated = portalService.confirmAvatarUpload(
                jwt.getSubject(), patientId, request.objectKey());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã cập nhật ảnh đại diện", updated));
    }

    /** The patient's completed outpatient visits, the most recent first. */
    @GetMapping("/encounters")
    public ResponseEntity<BaseResponse<List<PatientEncounterSummaryResponse>>> listEncounters(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + PatientConstants.PORTAL_DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > PatientConstants.PORTAL_MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + PatientConstants.PORTAL_MAX_PAGE_SIZE);
        }
        Page<PatientEncounterSummaryResponse> result = encounterService.listCompletedEncounters(jwt.getSubject(),
                patientId, PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Lịch sử khám ngoại trú", result.getContent(), meta));
    }

    /** One completed outpatient visit of the patient. */
    @GetMapping("/encounters/{encounterId}")
    public ResponseEntity<BaseResponse<PatientEncounterDetailResponse>> getEncounterDetail(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @RequestParam(required = false) String patientId) {
        PatientEncounterDetailResponse detail = encounterService.getCompletedEncounter(jwt.getSubject(), patientId,
                encounterId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Chi tiết lượt khám", detail));
    }

    /** The patient's inpatient admissions that ended with a discharge, the most recent first. */
    @GetMapping("/inpatient-records")
    public ResponseEntity<BaseResponse<List<PatientInpatientSummaryResponse>>> listInpatientRecords(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + PatientConstants.PORTAL_DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > PatientConstants.PORTAL_MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + PatientConstants.PORTAL_MAX_PAGE_SIZE);
        }
        Page<PatientInpatientSummaryResponse> result = inpatientService.listDischargedAdmissions(jwt.getSubject(),
                patientId, PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Hồ sơ điều trị nội trú", result.getContent(), meta));
    }

    /** The medicines the patient is taking now, the most recently prescribed first. */
    @GetMapping("/medications/current")
    public ResponseEntity<BaseResponse<List<PatientMedicationResponse>>> listCurrentMedications(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + PatientConstants.PORTAL_DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > PatientConstants.PORTAL_MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + PatientConstants.PORTAL_MAX_PAGE_SIZE);
        }
        Page<PatientMedicationResponse> result = medicationService.listCurrent(jwt.getSubject(), patientId,
                PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Đơn thuốc đang dùng", result.getContent(), meta));
    }

    /** The patient's paraclinical results the doctor has confirmed, the most recently completed first. */
    @GetMapping("/paraclinical-results")
    public ResponseEntity<BaseResponse<List<PatientParaclinicalResultSummaryResponse>>> listParaclinicalResults(
            @AuthenticationPrincipal Jwt jwt, @RequestParam(required = false) String patientId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + PatientConstants.PORTAL_DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > PatientConstants.PORTAL_MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + PatientConstants.PORTAL_MAX_PAGE_SIZE);
        }
        Page<PatientParaclinicalResultSummaryResponse> result = paraclinicalService
                .listPublishedResults(jwt.getSubject(), patientId, PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Kết quả cận lâm sàng", result.getContent(), meta));
    }

    /** One paraclinical result: the conclusion and the description of its files. */
    @GetMapping("/paraclinical-results/{detailId}")
    public ResponseEntity<BaseResponse<PatientParaclinicalResultDetailResponse>> getParaclinicalResultDetail(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId,
            @RequestParam(required = false) String patientId) {
        PatientParaclinicalResultDetailResponse detail = paraclinicalService
                .getPublishedResult(jwt.getSubject(), patientId, detailId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Chi tiết kết quả cận lâm sàng", detail));
    }

    /** A short-lived signed URL to view or download one file of a result; ask again when it expires. */
    @GetMapping("/paraclinical-results/{detailId}/attachments/{attachmentId}/download-url")
    public ResponseEntity<BaseResponse<AttachmentDownloadResponse>> getParaclinicalResultFileUrl(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId, @PathVariable String attachmentId,
            @RequestParam(required = false) String patientId) {
        AttachmentDownloadResponse file = paraclinicalService.downloadUrl(jwt.getSubject(), patientId, detailId,
                attachmentId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Liên kết xem tệp", file));
    }
}
