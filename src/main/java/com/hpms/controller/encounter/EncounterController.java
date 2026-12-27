package com.hpms.controller.encounter;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.ClinicalConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.controller.common.PageParams;
import com.hpms.dto.request.encounter.AddendumRequest;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.request.encounter.DeactivateAllergyRequest;
import com.hpms.dto.request.encounter.RecordAllergyRequest;
import com.hpms.dto.request.encounter.RecordMedicalHistoryRequest;
import com.hpms.dto.request.encounter.SignOffRequest;
import com.hpms.dto.request.encounter.UpdateBloodProfileRequest;
import com.hpms.dto.request.encounter.UpdateMedicalHistoryRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.encounter.AddendumResponse;
import com.hpms.dto.response.encounter.BloodProfileResponse;
import com.hpms.dto.response.encounter.CalledEncounterResponse;
import com.hpms.dto.response.encounter.DeactivatedAllergyResponse;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.ExaminationHealthRecordResponse;
import com.hpms.dto.response.encounter.MedicalHistoryEntryResponse;
import com.hpms.dto.response.encounter.MyEncounterResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.dto.response.encounter.RecordedAllergyResponse;
import com.hpms.dto.response.encounter.SignedEncounterResponse;
import com.hpms.service.encounter.AddendumOutcome;
import com.hpms.service.encounter.Caller;
import com.hpms.service.encounter.EncounterAddendumService;
import com.hpms.service.encounter.EncounterCallService;
import com.hpms.service.encounter.EncounterHealthRecordService;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.EncounterSignOffService;
import com.hpms.service.encounter.MyEncounterService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Outpatient encounters. Reception and the queues (UC-ADM-03): only the front desk (receptionists) registers a visit;
 * receptionists, nurses and doctors read the queues, a nurse or a doctor only those of their own departments.
 * Closing an encounter: sign-off and lock (UC-EXAM-03) and addenda on a locked encounter (UC-EXAM-04); doctors only,
 * and the service decides who may act on which encounter. Responses carry names and clinical data, so none of them
 * is cacheable.
 *
 * <p>The class is open to doctors; each reception endpoint states its own rule, which replaces the class rule.
 */
@RestController
@RequestMapping("/api/v1/encounters")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class EncounterController {

    private final EncounterIntakeService intakeService;
    private final EncounterQueueService queueService;
    private final EncounterQueueStream queueStream;
    private final EncounterCallService callService;
    private final EncounterHealthRecordService healthRecordService;
    private final MyEncounterService myEncounterService;
    private final EncounterSignOffService signOffService;
    private final EncounterAddendumService addendumService;

    public EncounterController(EncounterIntakeService intakeService, EncounterQueueService queueService,
                               EncounterQueueStream queueStream, EncounterCallService callService,
                               EncounterHealthRecordService healthRecordService, MyEncounterService myEncounterService,
                               EncounterSignOffService signOffService, EncounterAddendumService addendumService) {
        this.intakeService = intakeService;
        this.queueService = queueService;
        this.queueStream = queueStream;
        this.callService = callService;
        this.healthRecordService = healthRecordService;
        this.myEncounterService = myEncounterService;
        this.signOffService = signOffService;
        this.addendumService = addendumService;
    }

    /** Puts a patient in the queue of the department that follows from the classification and takes the next number. */
    @PostMapping
    @PreAuthorize(PatientConstants.RECEPTIONIST_ONLY)
    public ResponseEntity<BaseResponse<EncounterQueuedResponse>> receiveEncounter(
            Caller caller, @Valid @RequestBody CreateEncounterRequest request) {
        EncounterQueuedResponse queued = intakeService.receiveIntoQueue(request, caller.userId());
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.created("Tiếp nhận thành công", queued));
    }

    /**
     * Real-time channel of the queues the caller may read (Server-Sent Events). The client sends its bearer token and,
     * when it reconnects, the id of the last event it received; the stream ends when the token expires. Anything the
     * client may have missed is read again from {@code /queue}.
     */
    @GetMapping(path = "/queue/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize(EncounterConstants.CAN_READ_QUEUE_EXPRESSION)
    public ResponseEntity<SseEmitter> streamQueueEvents(
            Caller caller, @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
        // the stream lasts as long as the token, which is why it also needs the token itself
        SseEmitter emitter = queueStream.openQueueStream(caller,
                jwt.getClaimAsString(AuthConstants.CLAIM_SESSION_ID), jwt.getExpiresAt(), lastEventId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                // tell a reverse proxy not to hold the events back
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    /** Waiting visits of today, in calling order, read from the database. */
    @GetMapping("/queue")
    @PreAuthorize(EncounterConstants.CAN_READ_QUEUE_EXPRESSION)
    public ResponseEntity<BaseResponse<List<QueueItemResponse>>> listWaitingQueue(
            Caller caller,
            @RequestParam(required = false) String department,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + EncounterConstants.DEFAULT_PAGE_SIZE) int size) {
        Pageable pageable = PageParams.validatedPageable(page, size, EncounterConstants.MAX_PAGE_SIZE);

        Page<QueueItemResponse> queuePage = queueService.listWaitingQueueItems(caller,
                department == null || department.isBlank() ? null : department.strip(), pageable);
        PaginationMeta meta = PaginationMeta.of(queuePage.getNumber(), queuePage.getSize(),
                queuePage.getTotalElements());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Danh sách chờ khám", queuePage.getContent(), meta));
    }

    /**
     * The visits the signed-in doctor has open: in progress, or awaiting the results of tests. Lets the doctor find the
     * visit again after reloading the page or changing machine, since a visit that was called in is no longer in the
     * waiting queue.
     */
    @GetMapping("/mine")
    public ResponseEntity<BaseResponse<List<MyEncounterResponse>>> listMine(Caller caller) {
        List<MyEncounterResponse> mine = myEncounterService.listOpen(caller);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Phiên khám của tôi", mine));
    }

    /**
     * A doctor calls a waiting patient in: the visit starts, and the screens of the department are told the queue
     * number. The doctor is the one the token belongs to.
     */
    @PostMapping("/{encounterId}/call")
    public ResponseEntity<BaseResponse<CalledEncounterResponse>> callPatient(
            Caller caller, @PathVariable String encounterId) {
        CalledEncounterResponse called = callService.callPatient(caller, encounterId);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Đã gọi bệnh nhân vào khám", called));
    }

    /**
     * The health record of the patient of a visit, for the doctor who is examining it: the drug allergies and the
     * past and ongoing conditions. Called once the patient has been called in.
     */
    @GetMapping("/{encounterId}/health-record")
    public ResponseEntity<BaseResponse<ExaminationHealthRecordResponse>> readHealthRecord(
            Caller caller, @PathVariable String encounterId) {
        ExaminationHealthRecordResponse record = healthRecordService.read(caller, encounterId);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Hồ sơ sức khỏe của bệnh nhân", record));
    }

    /** Adds a drug allergy to the patient of a visit; only the doctor who is examining the visit may do it. */
    @PostMapping("/{encounterId}/health-record/allergies")
    public ResponseEntity<BaseResponse<RecordedAllergyResponse>> recordAllergy(
            Caller caller, @PathVariable String encounterId, @Valid @RequestBody RecordAllergyRequest request) {
        RecordedAllergyResponse recorded = healthRecordService.recordAllergy(caller, encounterId, request);
        return noStore(ResponseEntity.status(201))
                .body(BaseResponse.created("Đã ghi nhận tiền sử dị ứng thuốc", recorded));
    }

    /** Adds a past or ongoing condition to the patient of a visit; only the doctor who is examining it may do it. */
    @PostMapping("/{encounterId}/health-record/medical-histories")
    public ResponseEntity<BaseResponse<MedicalHistoryEntryResponse>> recordMedicalHistory(
            Caller caller, @PathVariable String encounterId,
            @Valid @RequestBody RecordMedicalHistoryRequest request) {
        MedicalHistoryEntryResponse recorded = healthRecordService.recordMedicalHistory(caller, encounterId,
                request);
        return noStore(ResponseEntity.status(201))
                .body(BaseResponse.created("Đã ghi nhận tiền sử bệnh lý", recorded));
    }

    /** Stops an allergy that was entered by mistake from applying; the entry is kept, never deleted. */
    @PostMapping("/{encounterId}/health-record/allergies/{allergyId}/deactivate")
    public ResponseEntity<BaseResponse<DeactivatedAllergyResponse>> deactivateAllergy(
            Caller caller, @PathVariable String encounterId, @PathVariable String allergyId,
            @Valid @RequestBody DeactivateAllergyRequest request) {
        DeactivatedAllergyResponse deactivated = healthRecordService.deactivateAllergy(caller, encounterId,
                allergyId, request);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Đã ngưng áp dụng dị ứng thuốc", deactivated));
    }

    /** Changes the status or the notes of a condition, for example when the patient has been treated. */
    @PatchMapping("/{encounterId}/health-record/medical-histories/{historyId}")
    public ResponseEntity<BaseResponse<MedicalHistoryEntryResponse>> updateMedicalHistory(
            Caller caller, @PathVariable String encounterId, @PathVariable String historyId,
            @Valid @RequestBody UpdateMedicalHistoryRequest request) {
        MedicalHistoryEntryResponse updated = healthRecordService.updateMedicalHistory(caller, encounterId,
                historyId, request);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Đã cập nhật tiền sử bệnh lý", updated));
    }

    /** Updates the ABO blood type and Rh factor on the patient's lifetime health record. */
    @PatchMapping("/{encounterId}/health-record/blood-profile")
    public ResponseEntity<BaseResponse<BloodProfileResponse>> updateBloodProfile(
            Caller caller, @PathVariable String encounterId,
            @Valid @RequestBody UpdateBloodProfileRequest request) {
        BloodProfileResponse updated = healthRecordService.updateBloodProfile(caller, encounterId, request);
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Đã cập nhật nhóm máu và yếu tố Rh", updated));
    }

    @PostMapping("/{encounterId}/sign-off")
    public ResponseEntity<BaseResponse<SignedEncounterResponse>> signOff(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @Valid @RequestBody SignOffRequest request) {
        SignedEncounterResponse signed = signOffService.signOff(encounterId, request, jwt.getSubject());
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Đã ký duyệt và khóa phiếu khám", signed));
    }

    /**
     * The {@code Idempotency-Key} header is optional in the signature only so that a missing one is answered by the
     * service with the documented error ({@code CLI_011}) like a malformed one. A retry with the same key gets the
     * first addendum back with 200 and {@code Idempotent-Replayed: true}.
     */
    @PostMapping("/{encounterId}/addenda")
    public ResponseEntity<BaseResponse<AddendumResponse>> addAddendum(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody AddendumRequest request) {
        AddendumOutcome outcome = addendumService.add(encounterId, request, idempotencyKey, jwt.getSubject());
        if (outcome.replayed()) {
            return noStore(ResponseEntity.ok()).header(ClinicalConstants.REPLAYED_HEADER, "true")
                    .body(BaseResponse.ok("Phụ lục đã được ghi nhận trước đó", outcome.addendum()));
        }
        return noStore(ResponseEntity.status(201))
                .body(BaseResponse.created("Đã thêm phụ lục bệnh án", outcome.addendum()));
    }

    @GetMapping("/{encounterId}/addenda")
    public ResponseEntity<BaseResponse<List<AddendumResponse>>> listAddenda(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String encounterId) {
        List<AddendumResponse> addenda = addendumService.list(encounterId, jwt.getSubject());
        return noStore(ResponseEntity.ok()).body(BaseResponse.ok("Danh sách phụ lục bệnh án", addenda));
    }

    private static ResponseEntity.BodyBuilder noStore(ResponseEntity.BodyBuilder builder) {
        return builder.cacheControl(CacheControl.noStore()).header(HttpHeaders.PRAGMA, "no-cache");
    }
}
