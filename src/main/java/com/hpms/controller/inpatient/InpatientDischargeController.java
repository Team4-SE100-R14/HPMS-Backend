package com.hpms.controller.inpatient;

import com.hpms.common.Idempotent;
import com.hpms.constant.ClinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.dto.request.inpatient.DischargeRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.inpatient.DischargeResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.inpatient.InpatientDischargeService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Discharging a patient. Doctors only, and the service verifies that the doctor is the one in charge of the record.
 * The answer carries clinical data and is never cached.
 */
@RestController
@RequestMapping("/api/v1/inpatient-records/{inpatientId}/discharge")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class InpatientDischargeController {

    private final InpatientDischargeService dischargeService;

    public InpatientDischargeController(InpatientDischargeService dischargeService) {
        this.dischargeService = dischargeService;
    }

    /**
     * Discharges the patient and frees the bed. The same texts sent again for a record already discharged answer 200
     * with {@code Idempotent-Replayed: true} and change nothing.
     */
    @PostMapping
    public ResponseEntity<BaseResponse<DischargeResponse>> discharge(
            Caller caller, @PathVariable String inpatientId, @Valid @RequestBody DischargeRequest request) {
        Idempotent<DischargeResponse> result = dischargeService.discharge(caller, inpatientId, request);
        return IdempotentResponses.of(result.replayed(), HttpStatus.OK).body(BaseResponse.ok(result.replayed()
                ? "Bệnh nhân đã được xuất viện trước đó" : "Đã hoàn tất xuất viện", result.body()));
    }
}
