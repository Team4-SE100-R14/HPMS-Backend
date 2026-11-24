package com.hpms.controller.encounter;

import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.controller.common.PageParams;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.EncounterQueueStream;
import com.hpms.service.encounter.Caller;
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

    public EncounterController(EncounterIntakeService intakeService, EncounterQueueService queueService,
                               EncounterQueueStream queueStream) {
        this.intakeService = intakeService;
        this.queueService = queueService;
        this.queueStream = queueStream;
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
        SseEmitter emitter = queueStream.openQueueStream(caller, jwt.getExpiresAt(), lastEventId);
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
}
