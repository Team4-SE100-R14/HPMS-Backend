package com.hpms.controller.inpatient;

import com.hpms.constant.InpatientConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.controller.common.PageParams;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.inpatient.InpatientQueueItemResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.InpatientQueueService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The patients admitted and waiting for a bed. Nurses and doctors only, and each sees the departments of their own
 * token; the answer carries patient data and is never cached.
 */
@RestController
@RequestMapping("/api/v1/inpatient-records")
@PreAuthorize(InpatientConstants.QUEUE_READERS)
public class InpatientQueueController {

    private final InpatientQueueService queueService;

    public InpatientQueueController(InpatientQueueService queueService) {
        this.queueService = queueService;
    }

    /** The waiting patients, the ones waiting longest first; {@code department} narrows it to one of the caller's. */
    @GetMapping("/queue")
    public ResponseEntity<BaseResponse<List<InpatientQueueItemResponse>>> listWaitingQueue(
            Caller caller,
            @RequestParam(required = false) String department,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + InpatientConstants.QUEUE_DEFAULT_PAGE_SIZE) int size) {
        Pageable pageable = PageParams.validatedPageable(page, size, InpatientConstants.QUEUE_MAX_PAGE_SIZE);

        Page<InpatientQueueItemResponse> waiting = queueService.listWaitingQueue(caller,
                department == null || department.isBlank() ? null : department.strip(), pageable);
        PaginationMeta meta = PaginationMeta.of(waiting.getNumber(), waiting.getSize(), waiting.getTotalElements());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.okPaged("Danh sách bệnh nhân chờ xếp giường", waiting.getContent(), meta));
    }
}
