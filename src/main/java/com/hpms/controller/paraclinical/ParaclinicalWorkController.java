package com.hpms.controller.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailUpdateResponse;
import com.hpms.dto.response.paraclinical.WorklistItemResponse;
import com.hpms.enums.ParaclinicalServiceType;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.paraclinical.ParaclinicalWorkflowService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The technician's side of paraclinical work: the worklist and intake (UC-CLS-02). Every route carries patient data,
 * so none is cached.
 *
 * <p>The worklist is closed to every other role by the URL rule. Intake is not: the service decides who may take a
 * line, so a doctor or a nurse who tries gets the specific refusal the use case asks for (and an audit entry), not a
 * generic 403.
 */
@RestController
@RequestMapping("/api/v1/paraclinical")
public class ParaclinicalWorkController {

    private final ParaclinicalWorkflowService workflowService;

    public ParaclinicalWorkController(ParaclinicalWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @GetMapping("/worklist")
    @PreAuthorize(ParaclinicalConstants.TECHNICIAN_ONLY)
    public ResponseEntity<BaseResponse<List<WorklistItemResponse>>> worklist(
            @RequestParam(required = false) ParaclinicalServiceType type,
            @RequestParam(required = false) ParaclinicalStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + ParaclinicalConstants.WORKLIST_DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > ParaclinicalConstants.WORKLIST_MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + ParaclinicalConstants.WORKLIST_MAX_PAGE_SIZE);
        }
        Page<WorklistItemResponse> result = workflowService.worklist(type, status, PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.okPaged("Danh sách công việc cận lâm sàng", result.getContent(), meta));
    }

    @PostMapping("/details/{detailId}/accept")
    public ResponseEntity<BaseResponse<ParaclinicalDetailUpdateResponse>> accept(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId) {
        ParaclinicalDetailUpdateResponse accepted = workflowService.accept(detailId, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Đã tiếp nhận dịch vụ cận lâm sàng", accepted));
    }
}
