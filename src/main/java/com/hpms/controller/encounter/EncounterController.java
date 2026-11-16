package com.hpms.controller.encounter;

import com.hpms.constant.AuthConstants;
import com.hpms.constant.EncounterConstants;
import com.hpms.constant.PatientConstants;
import com.hpms.dto.request.encounter.CreateEncounterRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.encounter.EncounterQueuedResponse;
import com.hpms.dto.response.encounter.QueueItemResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.encounter.EncounterIntakeService;
import com.hpms.service.encounter.EncounterQueueService;
import com.hpms.service.encounter.QueueViewer;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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

    public EncounterController(EncounterIntakeService intakeService, EncounterQueueService queueService) {
        this.intakeService = intakeService;
        this.queueService = queueService;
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
        List<String> departments = jwt.getClaimAsStringList(AuthConstants.CLAIM_DEPARTMENT_IDS);
        QueueViewer viewer = new QueueViewer(jwt.getSubject(), jwt.getClaimAsString(AuthConstants.CLAIM_ROLE),
                departments == null ? List.of() : departments);

        Page<QueueItemResponse> result = queueService.list(viewer,
                department == null || department.isBlank() ? null : department.strip(), PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.okPaged("Danh sách chờ khám", result.getContent(), meta));
    }
}
