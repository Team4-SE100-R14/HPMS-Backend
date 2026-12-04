package com.hpms.controller.prescription;

import com.hpms.common.Idempotent;
import com.hpms.constant.ClinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.prescription.LockPrescriptionRequest;
import com.hpms.dto.request.prescription.ReplacePrescriptionRequest;
import com.hpms.dto.request.prescription.SafetyCheckRequest;
import com.hpms.dto.request.prescription.SavePrescriptionRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.prescription.PrescriptionResponse;
import com.hpms.dto.response.prescription.PrescriptionWorkspaceResponse;
import com.hpms.dto.response.prescription.SafetyCheckResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.prescription.PrescriptionSafetyService;
import com.hpms.service.prescription.PrescriptionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The electronic prescription controller (UC-PRES-04.1 to UC-PRES-04.5). Doctors only; which visit a doctor may prescribe for is
 * verified by the service layer.
 *
 * <p>Nothing reaches database persistence until the first save: the doctor adds, changes and removes lines on the UI,
 * and the whole draft is sent with {@code POST} the first time and with {@code PUT} afterwards.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class PrescriptionController {

    private final PrescriptionService prescriptionService;
    private final PrescriptionSafetyService safetyService;

    public PrescriptionController(PrescriptionService prescriptionService,
                                  PrescriptionSafetyService safetyService) {
        this.prescriptionService = prescriptionService;
        this.safetyService = safetyService;
    }

    /**
     * What the prescribing screen of a visit opens with (UC-PRES-04.1.a): the saved draft and the prescription in force,
     * each with its lines. Both are {@code null} when nothing was saved yet.
     */
    @GetMapping("/encounters/{encounterId}/prescription")
    public ResponseEntity<BaseResponse<PrescriptionWorkspaceResponse>> openWorkspace(
            Caller caller, @PathVariable String encounterId
    ) {
        PrescriptionWorkspaceResponse workspace = prescriptionService.openWorkspace(caller, encounterId);
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đơn thuốc của lượt khám", workspace));
    }

    /**
     * The first save of the draft: creates the prescription, numbers it {@code DT-YY-xxxx} and stores its lines. With
     * an {@code Idempotency-Key}, the same request sent again gets that draft back with 200 and
     * {@code Idempotent-Replayed: true}.
     */
    @PostMapping("/encounters/{encounterId}/prescriptions")
    public ResponseEntity<BaseResponse<PrescriptionResponse>> createDraft(
            Caller caller, @PathVariable String encounterId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody SavePrescriptionRequest request
    ) {
        Idempotent<PrescriptionResponse> created =
                prescriptionService.createDraft(caller, encounterId, request, idempotencyKey);
        return IdempotentResponses.of(created.replayed(), HttpStatus.CREATED).body(created.replayed()
                ? BaseResponse.ok("Đơn thuốc nháp đã được lưu trước đó", created.body())
                : BaseResponse.created("Đã lưu đơn thuốc nháp", created.body()));
    }

    /** Saves the draft again (UC-PRES-04.1.e): its instructions and lines become what the request specifies. */
    @PutMapping("/prescriptions/{prescriptionId}")
    public ResponseEntity<BaseResponse<PrescriptionResponse>> saveDraft(
            Caller caller, @PathVariable String prescriptionId, @Valid @RequestBody SavePrescriptionRequest request
    ) {
        PrescriptionResponse saved = prescriptionService.saveDraft(caller, prescriptionId, request);
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đã lưu đơn thuốc nháp", saved));
    }

    /** Cancels a draft (UC-PRES-04.1.f): the record is kept, as cancelled. A locked prescription is never cancelled. */
    @PostMapping("/prescriptions/{prescriptionId}/cancel")
    public ResponseEntity<BaseResponse<PrescriptionResponse>> cancel(
            Caller caller, @PathVariable String prescriptionId
    ) {
        Idempotent<PrescriptionResponse> cancelled = prescriptionService.cancel(caller, prescriptionId);
        return IdempotentResponses.of(cancelled.replayed(), HttpStatus.OK)
                .body(BaseResponse.ok("Đã hủy đơn thuốc nháp", cancelled.body()));
    }

    /**
     * Evaluates medication safety (UC-PRES-04.3, 04.4, 04.5): cross-checks allergies and drug-drug interactions.
     * Records an append-only snapshot into medication_safety_check.
     */
    @PostMapping("/prescriptions/{prescriptionId}/safety-check")
    public ResponseEntity<BaseResponse<SafetyCheckResponse>> evaluateSafety(
            Caller caller,
            @PathVariable String prescriptionId,
            @Valid @RequestBody(required = false) SafetyCheckRequest request
    ) {
        SafetyCheckResponse response = safetyService.evaluate(
                caller, prescriptionId, request != null ? request : new SafetyCheckRequest(null));
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Kết quả kiểm tra an toàn đơn thuốc", response));
    }

    /** Reads the latest medication safety check snapshot of a prescription (UC-PRES-04.5). */
    @GetMapping("/prescriptions/{prescriptionId}/safety-check")
    public ResponseEntity<BaseResponse<SafetyCheckResponse>> getLatestSafetyCheck(
            Caller caller, @PathVariable String prescriptionId
    ) {
        SafetyCheckResponse response = safetyService.getLatest(caller, prescriptionId);
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Kết quả kiểm tra an toàn mới nhất", response));
    }

    /**
     * Locks / signs an electronic prescription (UC-PRES-04.6): status becomes LOCKED, making it legally final and immutable.
     * Enforces clinical safety check rules (requires safety check snapshot, rejects BLOCK, requires justification on WARNING).
     */
    @PostMapping("/prescriptions/{prescriptionId}/lock")
    public ResponseEntity<BaseResponse<PrescriptionResponse>> lock(
            Caller caller,
            @PathVariable String prescriptionId,
            @Valid @RequestBody(required = false) LockPrescriptionRequest request
    ) {
        Idempotent<PrescriptionResponse> locked = prescriptionService.lock(caller, prescriptionId, request);
        return IdempotentResponses.of(locked.replayed(), HttpStatus.OK)
                .body(BaseResponse.ok("Đã ký và khóa đơn thuốc chính thức", locked.body()));
    }

    /**
     * Supersedes a locked prescription with a new draft replacement (UC-PRES-04.7).
     * Copies all medication lines from the parent prescription and links parentPrescriptionId.
     */
    @PostMapping("/prescriptions/{prescriptionId}/replace")
    public ResponseEntity<BaseResponse<PrescriptionResponse>> replace(
            Caller caller,
            @PathVariable String prescriptionId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReplacePrescriptionRequest request
    ) {
        Idempotent<PrescriptionResponse> replacement =
                prescriptionService.replace(caller, prescriptionId, request, idempotencyKey);
        return IdempotentResponses.of(replacement.replayed(), HttpStatus.CREATED).body(replacement.replayed()
                ? BaseResponse.ok("Đơn thuốc thay thế đã được tạo trước đó", replacement.body())
                : BaseResponse.created("Đã tạo đơn thuốc thay thế", replacement.body()));
    }
}
