package com.hpms.controller.encounter;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.dto.request.encounter.CodeRedRequest;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.encounter.CodeRedResponse;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.encounter.CodeRedService;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.QueueViewer;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * Reception of a visit and the reception queues (UC-ADM-03). Only the front desk (receptionists) registers a visit;
 * receptionists, nurses and doctors read the queues, a nurse or a doctor only those of their own departments.
 * Responses carry names and reasons for a visit, so none of them is cacheable.
 */
@RestController
@RequestMapping("/api/v1/encounters")
public class EncounterController {

    private final EncounterIntakeService intakeService;
    private final EncounterQueueService queueService;
    private final EncounterQueueStream queueStream;
    private final CodeRedService codeRedService;

    public EncounterController(EncounterIntakeService intakeService, EncounterQueueService queueService,
                               EncounterQueueStream queueStream, CodeRedService codeRedService) {
        this.intakeService = intakeService;
        this.queueService = queueService;
        this.queueStream = queueStream;
        this.codeRedService = codeRedService;
    }

    /** Puts a patient in the queue of the department that follows from the classification and takes the next number. */
    @PostMapping
    @PreAuthorize(PatientConstants.RECEPTIONIST_ONLY)
    public ResponseEntity<BaseResponse<EncounterQueuedResponse>> register(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateEncounterRequest request) {
        EncounterQueuedResponse queued = intakeService.register(request, jwt.getSubject());
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.created("Tiếp nhận thành công", queued));
    }

    /**
     * Puts a patient in a life-threatening state at the head of the emergency queue before anyone has asked who they
     * are. The only input is the patient's condition; the patient, the visit and the numbers are created here.
     */
    @PostMapping("/code-red")
    @PreAuthorize(EncounterConstants.CODE_RED_STARTERS)
    public ResponseEntity<BaseResponse<CodeRedResponse>> codeRed(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CodeRedRequest request) {
        CodeRedResponse started = codeRedService.activate(request, viewerOf(jwt));
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.created("Đã kích hoạt Code Red", started));
    }

    /**
     * Real-time channel of the queues the caller may read (Server-Sent Events). The client sends its bearer token and,
     * when it reconnects, the id of the last event it received; the stream ends when the token expires. Anything the
     * client may have missed is read again from {@code /queue}.
     */
    @GetMapping(path = "/queue/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize(EncounterConstants.QUEUE_VIEWERS)
    public ResponseEntity<SseEmitter> stream(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId) {
        SseEmitter emitter = queueStream.subscribe(viewerOf(jwt), jwt.getExpiresAt(), lastEventId);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                // tell a reverse proxy not to hold the events back
                .header("X-Accel-Buffering", "no")
                .body(emitter);
    }

    /** Waiting visits of today, in calling order, read from the database. */
    @GetMapping("/queue")
    @PreAuthorize(EncounterConstants.QUEUE_VIEWERS)
    public ResponseEntity<BaseResponse<List<QueueItemResponse>>> queue(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) String department,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + EncounterConstants.DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > EncounterConstants.MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + EncounterConstants.MAX_PAGE_SIZE);
        }

        Page<QueueItemResponse> result = queueService.list(viewerOf(jwt),
                department == null || department.isBlank() ? null : department.strip(), PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Danh sách chờ khám", result.getContent(), meta));
    }

    /** The caller as the queue rules see them: user, role and the departments of the token. */
    private static QueueViewer viewerOf(Jwt jwt) {
        List<String> departments = jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        return new QueueViewer(jwt.getSubject(), jwt.getClaimAsString(AuthConstants.CLAIM_ROLE),
                departments == null ? List.of() : departments);
    }
}
