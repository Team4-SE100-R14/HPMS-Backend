package com.hpms.controller.transfer;

import com.hpms.common.Idempotent;
import com.hpms.constant.ClinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.transfer.CancelTransferRequest;
import com.hpms.dto.request.transfer.ConfirmDepartureRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.transfer.HospitalTransferResponse;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.transfer.HospitalTransferDepartureService;
import com.hpms.service.transfer.HospitalTransferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * One transfer form: read, cancelled, or carried out when the patient leaves. Doctors only, and the services verify
 * that the doctor is the one of the visit. The answers are never cached.
 */
@RestController
@RequestMapping("/api/v1/hospital-transfers/{transferId}")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class HospitalTransferController {

    private final HospitalTransferService transferService;
    private final HospitalTransferDepartureService departureService;

    public HospitalTransferController(HospitalTransferService transferService,
                                      HospitalTransferDepartureService departureService) {
        this.transferService = transferService;
        this.departureService = departureService;
    }

    /** The whole form, to read and to print. */
    @GetMapping
    public ResponseEntity<BaseResponse<HospitalTransferResponse>> viewTransfer(Caller caller,
                                                                               @PathVariable String transferId) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(
                "Chi tiết phiếu chuyển viện", transferService.view(caller, transferId)));
    }

    /** Withdraws the form; the visit goes on. */
    @PostMapping("/cancel")
    public ResponseEntity<BaseResponse<TransferSummaryResponse>> cancelTransfer(
            Caller caller, @PathVariable String transferId, @Valid @RequestBody CancelTransferRequest request) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(
                "Đã hủy phiếu chuyển viện", transferService.cancel(caller, transferId, request)));
    }

    /** Records that the patient has left, which completes and locks the visit. */
    @PostMapping("/departure")
    public ResponseEntity<BaseResponse<TransferSummaryResponse>> confirmDeparture(
            Caller caller, @PathVariable String transferId, @Valid @RequestBody ConfirmDepartureRequest request) {
        Idempotent<TransferSummaryResponse> departed = departureService.confirm(caller, transferId, request);
        return IdempotentResponses.of(departed.replayed(), HttpStatus.OK).body(BaseResponse.ok(departed.replayed()
                ? "Bệnh nhân đã được xác nhận rời viện trước đó"
                : "Đã xác nhận bệnh nhân rời viện, phiếu khám đã khóa", departed.body()));
    }
}
