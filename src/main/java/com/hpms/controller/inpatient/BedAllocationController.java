package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.constant.InpatientConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.inpatient.AllocateBedRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.inpatient.BedCardResponse;
import com.hpms.dto.response.inpatient.BedDetailResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.BedAllocationService;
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
 * Giving a patient who waits for a bed one of the free beds of the treating department. Nurses and doctors of that
 * department only; the answers carry patient data and are never cached.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize(InpatientConstants.BED_ASSIGNERS)
public class BedAllocationController {

    private final BedAllocationService allocationService;

    public BedAllocationController(BedAllocationService allocationService) {
        this.allocationService = allocationService;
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
}
