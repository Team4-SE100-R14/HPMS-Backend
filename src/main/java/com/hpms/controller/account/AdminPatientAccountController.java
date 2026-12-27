package com.hpms.controller.account;

import com.hpms.constant.AccountConstants;
import com.hpms.dto.request.account.AccountReasonRequest;
import com.hpms.dto.response.account.PatientAccountAdminResponse;
import com.hpms.dto.response.account.PatientTemporaryPasswordResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.common.PaginationMeta;
import com.hpms.enums.AccountStatus;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.account.PatientAccountAdminService;
import com.hpms.util.TextUtil;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Patient login management for administrators. {@code SecurityConfig} restricts {@code /api/v1/admin/**} to the
 * ADMIN role. A new temporary password is not cacheable.
 */
@RestController
@RequestMapping("/api/v1/admin/patient-accounts")
public class AdminPatientAccountController {

    private final PatientAccountAdminService patientAccountAdminService;

    public AdminPatientAccountController(PatientAccountAdminService patientAccountAdminService) {
        this.patientAccountAdminService = patientAccountAdminService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<PatientAccountAdminResponse>>> list(
            @RequestParam(required = false) String status,
            @RequestParam(name = "q", required = false) String text,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String normalizedStatus = TextUtil.blankToNull(status);
        if (normalizedStatus != null && !AccountStatus.isValid(normalizedStatus)
                && !"NO_ACCOUNT".equals(normalizedStatus)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trạng thái lọc phải là ACTIVE, LOCKED hoặc NO_ACCOUNT");
        }
        if (page < 0 || size < 1 || size > AccountConstants.MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + AccountConstants.MAX_PAGE_SIZE);
        }
        Page<PatientAccountAdminResponse> result = patientAccountAdminService.list(
                new PatientAccountAdminService.Query(normalizedStatus, TextUtil.blankToNull(text)),
                PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return ResponseEntity.ok(BaseResponse.okPaged(result.getContent(), meta));
    }

    @GetMapping("/{patientCode}")
    public ResponseEntity<BaseResponse<PatientAccountAdminResponse>> get(@PathVariable String patientCode) {
        return ResponseEntity.ok(BaseResponse.ok(patientAccountAdminService.get(patientCode)));
    }

    @PostMapping("/{patientCode}/lock")
    public ResponseEntity<BaseResponse<Void>> lock(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String patientCode,
            @Valid @RequestBody AccountReasonRequest request) {
        patientAccountAdminService.lock(patientCode, request.reason(), jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã khoá tài khoản bệnh nhân"));
    }

    @PostMapping("/{patientCode}/unlock")
    public ResponseEntity<BaseResponse<Void>> unlock(@AuthenticationPrincipal Jwt jwt, @PathVariable String patientCode) {
        patientAccountAdminService.unlock(patientCode, jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã mở khoá tài khoản bệnh nhân"));
    }

    @PostMapping("/{patientCode}/reset-password")
    public ResponseEntity<BaseResponse<PatientTemporaryPasswordResponse>> resetPassword(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String patientCode) {
        PatientTemporaryPasswordResponse response = patientAccountAdminService.resetPassword(patientCode, jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã đặt lại mật khẩu", response));
    }

    @PostMapping("/{patientCode}/reset-mfa")
    public ResponseEntity<BaseResponse<Void>> resetMfa(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String patientCode,
            @Valid @RequestBody AccountReasonRequest request) {
        patientAccountAdminService.resetMfa(patientCode, request.reason(), jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok(
                "Đã đặt lại xác thực 2 bước. Bệnh nhân sẽ đăng ký lại ở lần đăng nhập tiếp theo"));
    }

    @PostMapping("/{patientCode}/health-record/lock")
    public ResponseEntity<BaseResponse<PatientAccountAdminResponse>> lockHealthRecord(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String patientCode,
            @Valid @RequestBody AccountReasonRequest request) {
        PatientAccountAdminResponse response = patientAccountAdminService.lockHealthRecord(
                patientCode, request.reason(), jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã khoá hồ sơ sức khỏe của bệnh nhân", response));
    }
}
