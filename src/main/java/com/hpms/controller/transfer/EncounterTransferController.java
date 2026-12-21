package com.hpms.controller.transfer;

import com.hpms.common.Idempotent;
import com.hpms.constant.ClinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.transfer.SignTransferRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.transfer.TransferDraftResponse;
import com.hpms.dto.response.transfer.TransferSummaryResponse;
import com.hpms.service.encounter.Caller;
import com.hpms.service.transfer.HospitalTransferService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The transfer forms of a visit. Doctors only, and the service verifies that the doctor is the one of the visit. The
 * answers are never cached.
 */
@RestController
@RequestMapping("/api/v1/encounters/{encounterId}/transfers")
@PreAuthorize(ClinicalConstants.DOCTOR_ONLY)
public class EncounterTransferController {

    private final HospitalTransferService transferService;

    public EncounterTransferController(HospitalTransferService transferService) {
        this.transferService = transferService;
    }

    /** What the system fills in on a new form; nothing is stored. */
    @GetMapping("/draft")
    public ResponseEntity<BaseResponse<TransferDraftResponse>> prepareTransfer(Caller caller,
                                                                               @PathVariable String encounterId) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(
                "Thông tin điền sẵn của phiếu chuyển viện", transferService.prepare(caller, encounterId)));
    }

    /**
     * Signs a form; the visit stays open. The {@code Idempotency-Key} header is optional in the signature only so
     * that a missing one is answered by the service with the documented error, like a malformed one.
     */
    @PostMapping
    public ResponseEntity<BaseResponse<TransferSummaryResponse>> signTransfer(
            Caller caller, @PathVariable String encounterId,
            @RequestHeader(name = ClinicalConstants.IDEMPOTENCY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody SignTransferRequest request) {
        Idempotent<TransferSummaryResponse> signed =
                transferService.sign(caller, encounterId, request, idempotencyKey);
        return IdempotentResponses.of(signed.replayed(), HttpStatus.CREATED).body(signed.replayed()
                ? BaseResponse.ok("Phiếu chuyển viện đã được ký trước đó", signed.body())
                : BaseResponse.created("Đã ký phiếu chuyển viện, chờ bệnh nhân rời viện", signed.body()));
    }

    /** All forms of the visit, the latest first. */
    @GetMapping
    public ResponseEntity<BaseResponse<List<TransferSummaryResponse>>> listTransfers(
            Caller caller, @PathVariable String encounterId) {
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok(
                "Danh sách phiếu chuyển viện của lượt khám", transferService.list(caller, encounterId)));
    }
}
