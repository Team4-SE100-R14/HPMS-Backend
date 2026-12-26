package com.hpms.controller.paraclinical;

import com.hpms.constant.ParaclinicalConstants;
import com.hpms.controller.IdempotentResponses;
import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.paraclinical.AbortUploadRequest;
import com.hpms.dto.request.paraclinical.CompleteUploadRequest;
import com.hpms.dto.request.paraclinical.InitiateUploadRequest;
import com.hpms.dto.request.paraclinical.SaveResultRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.dto.response.paraclinical.AttachmentDownloadResponse;
import com.hpms.dto.response.paraclinical.InitiateUploadResponse;
import com.hpms.dto.response.paraclinical.MediaAttachmentResponse;
import com.hpms.dto.response.paraclinical.ParaclinicalDetailUpdateResponse;
import com.hpms.dto.response.paraclinical.WorklistItemResponse;
import com.hpms.enums.ParaclinicalServiceType;
import com.hpms.enums.ParaclinicalStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.common.Idempotent;
import com.hpms.service.paraclinical.ParaclinicalAttachmentService;
import com.hpms.service.paraclinical.ParaclinicalWorkflowService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The technician's side of paraclinical work: the worklist and intake (UC-CLS-02) and result files (UC-CLS-03). Every route carries patient data,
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
    private final ParaclinicalAttachmentService attachmentService;

    public ParaclinicalWorkController(ParaclinicalWorkflowService workflowService,
                                      ParaclinicalAttachmentService attachmentService) {
        this.workflowService = workflowService;
        this.attachmentService = attachmentService;
    }

    @GetMapping("/worklist")
    @PreAuthorize(ParaclinicalConstants.TECHNICIAN_ONLY)
    public ResponseEntity<BaseResponse<List<WorklistItemResponse>>> worklist(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) ParaclinicalServiceType type,
            @RequestParam(required = false) ParaclinicalStatus status,
            @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + ParaclinicalConstants.WORKLIST_DEFAULT_PAGE_SIZE) int size) {
        if (page < 0 || size < 1 || size > ParaclinicalConstants.WORKLIST_MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + ParaclinicalConstants.WORKLIST_MAX_PAGE_SIZE);
        }
        Page<WorklistItemResponse> result = mine
                ? workflowService.myWorklist(type, status, jwt.getSubject(), PageRequest.of(page, size))
                : workflowService.worklist(type, status, PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.okPaged("Danh sách công việc cận lâm sàng", result.getContent(), meta));
    }

    @GetMapping("/details/{detailId}")
    @PreAuthorize(ParaclinicalConstants.TECHNICIAN_ONLY)
    public ResponseEntity<BaseResponse<ParaclinicalDetailUpdateResponse>> getDetail(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId) {
        ParaclinicalDetailUpdateResponse detail = workflowService.getDetail(detailId, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Chi tiết dịch vụ cận lâm sàng", detail));
    }

    @PostMapping("/details/{detailId}/accept")
    public ResponseEntity<BaseResponse<ParaclinicalDetailUpdateResponse>> accept(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId) {
        Idempotent<ParaclinicalDetailUpdateResponse> accepted = workflowService.accept(detailId, jwt.getSubject());
        return IdempotentResponses.of(accepted.replayed(), HttpStatus.OK)
                .body(BaseResponse.ok("Đã tiếp nhận dịch vụ cận lâm sàng", accepted.body()));
    }

    @PostMapping("/details/{detailId}/result")
    public ResponseEntity<BaseResponse<ParaclinicalDetailUpdateResponse>> saveResult(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId,
            @Valid @RequestBody SaveResultRequest request) {
        Idempotent<ParaclinicalDetailUpdateResponse> saved = workflowService.saveResult(detailId, request, jwt.getSubject());
        return IdempotentResponses.of(saved.replayed(), HttpStatus.OK)
                .body(BaseResponse.ok("Đã lưu kết quả kỹ thuật", saved.body()));
    }

    // ------------------------------------------------------------------
    // Result files (UC-CLS-03): the browser uploads straight to the object store
    // ------------------------------------------------------------------

    @PostMapping("/details/{detailId}/attachments/initiate")
    public ResponseEntity<BaseResponse<InitiateUploadResponse>> initiateUpload(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId,
            @Valid @RequestBody InitiateUploadRequest request) {
        InitiateUploadResponse upload = attachmentService.initiate(detailId, request, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đã cấp đường dẫn tải tệp lên", upload));
    }

    @PostMapping("/details/{detailId}/attachments/complete")
    public ResponseEntity<BaseResponse<MediaAttachmentResponse>> completeUpload(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId,
            @Valid @RequestBody CompleteUploadRequest request) {
        Idempotent<MediaAttachmentResponse> attached = attachmentService.complete(detailId, request, jwt.getSubject());
        return IdempotentResponses.of(attached.replayed(), HttpStatus.CREATED).body(attached.replayed()
                ? BaseResponse.ok("Tệp kết quả đã được đính kèm trước đó", attached.body())
                : BaseResponse.created("Đã đính kèm tệp kết quả", attached.body()));
    }

    @PostMapping("/details/{detailId}/attachments/abort")
    public ResponseEntity<BaseResponse<Void>> abortUpload(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId,
            @Valid @RequestBody AbortUploadRequest request) {
        attachmentService.abort(detailId, request, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đã hủy phiên tải tệp lên"));
    }

    @DeleteMapping("/details/{detailId}/attachments/{attachmentId}")
    public ResponseEntity<BaseResponse<Void>> deleteAttachment(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId, @PathVariable String attachmentId) {
        attachmentService.delete(detailId, attachmentId, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đã xóa tệp đính kèm"));
    }

    @GetMapping("/details/{detailId}/attachments/{attachmentId}/download-url")
    public ResponseEntity<BaseResponse<AttachmentDownloadResponse>> downloadUrl(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String detailId, @PathVariable String attachmentId) {
        AttachmentDownloadResponse download = attachmentService.downloadUrl(detailId, attachmentId, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok()).body(BaseResponse.ok("Đường dẫn xem tệp đính kèm", download));
    }
}
