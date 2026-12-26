package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.constant.InpatientConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.inpatient.AllocateBedRequest;
import com.hpms.dto.request.inpatient.TransferBedRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.BedAllocationService;
import com.hpms.service.inpatient.BedReadinessService;
import com.hpms.service.inpatient.BedTransferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Giving a patient who waits for a bed one of the free beds of the treating department, moving a patient to another
 * bed, and confirming that a bed is ready again. Nurses and doctors of that department only; the answers carry patient data and are never cached.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize(InpatientConstants.BED_ASSIGNERS)
public class BedAllocationController {

    private final BedAllocationService allocationService;
    private final BedTransferService transferService;
    private final BedReadinessService readinessService;

    public BedAllocationController(BedAllocationService allocationService, BedTransferService transferService,
                                   BedReadinessService readinessService) {
        this.allocationService = allocationService;
        this.transferService = transferService;
        this.readinessService = readinessService;
    }

    /** The free beds of the department that treats the patient; an empty list means no bed is free. */
    @GetMapping("/beds/available")
    public ResponseEntity<BaseResponse<List<BedCardResponse>>> listAvailableBeds(
            Caller caller, @RequestParam String inpatientId) {
        List<BedCardResponse> beds = allocationService.listAvailableBeds(caller, inpatientId.strip());
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(beds));
    }

    /**
     * Gives the bed to the patient. The same request sent again by the same person answers 200 with
     * {@code Idempotent-Replayed: true} and changes nothing.
     */
    @PostMapping("/inpatient-records/{inpatientId}/bed-allocation")
    public ResponseEntity<BaseResponse<BedDetailResponse>> allocateBed(
            Caller caller, @PathVariable String inpatientId, @Valid @RequestBody AllocateBedRequest request) {
        Idempotent<BedDetailResponse> bed = allocationService.allocateBed(caller, inpatientId, request.bedId());
        return IdempotentResponses.of(bed.replayed(), HttpStatus.CREATED).body(bed.replayed()
                ? BaseResponse.ok("Bệnh nhân đã được xếp giường này trước đó", bed.body())
                : BaseResponse.created("Đã xếp giường cho bệnh nhân", bed.body()));
    }

    /**
     * Moves the patient to another free bed of the department. The same request sent again by the same person
     * answers 200 with {@code Idempotent-Replayed: true} and changes nothing.
     */
    @PostMapping("/inpatient-records/{inpatientId}/bed-transfer")
    @PreAuthorize(InpatientConstants.BED_TRANSFERRERS)
    public ResponseEntity<BaseResponse<BedDetailResponse>> transferBed(
            Caller caller, @PathVariable String inpatientId, @Valid @RequestBody TransferBedRequest request) {
        Idempotent<BedDetailResponse> bed = transferService.transferBed(
                caller, inpatientId, request.sourceBedId(), request.targetBedId(), request.reason());
        return IdempotentResponses.of(bed.replayed(), HttpStatus.CREATED).body(bed.replayed()
                ? BaseResponse.ok("Bệnh nhân đã được chuyển sang giường này trước đó", bed.body())
                : BaseResponse.created("Đã chuyển giường cho bệnh nhân", bed.body()));
    }

    /** Confirms that the bed was cleaned or repaired: it becomes free and can be given to a waiting patient. */
    @PostMapping("/beds/{bedId}/ready")
    @PreAuthorize(InpatientConstants.BED_TRANSFERRERS)
    public ResponseEntity<BaseResponse<BedDetailResponse>> markBedReady(Caller caller, @PathVariable String bedId) {
        BedDetailResponse bed = readinessService.markReady(caller, bedId);
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Giường đã sẵn sàng sử dụng", bed));
    }
}
