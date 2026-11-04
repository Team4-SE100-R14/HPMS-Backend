package com.hpms.controller;

import com.hpms.dto.request.AccountReasonRequest;
import com.hpms.dto.request.CreateStaffAccountRequest;
import com.hpms.dto.request.UpdateStaffAccountRequest;
import com.hpms.dto.response.BaseResponse;
import com.hpms.dto.response.PaginationMeta;
import com.hpms.dto.response.StaffAccountCreatedResponse;
import com.hpms.dto.response.StaffAccountResponse;
import com.hpms.dto.response.TemporaryPasswordResponse;
import com.hpms.exception.AppException;
import com.hpms.exception.SystemErrorCode;
import com.hpms.service.StaffAccountService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

/**
 * Staff account management for administrators. {@code SecurityConfig} restricts {@code /api/v1/admin/**} to the
 * ADMIN role. Responses that carry a temporary password are not cacheable.
 */
@RestController
@RequestMapping("/api/v1/admin/staff-accounts")
public class AdminStaffAccountController {

    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> STATUSES = Set.of("ACTIVE", "LOCKED");
    private static final Set<String> ROLES =
            Set.of("ADMIN", "DOCTOR", "NURSE", "PARACLINICAL_TECHNICIAN", "RECEPTIONIST");

    private final StaffAccountService staffAccountService;

    public AdminStaffAccountController(StaffAccountService staffAccountService) {
        this.staffAccountService = staffAccountService;
    }

    @PostMapping
    public ResponseEntity<BaseResponse<StaffAccountCreatedResponse>> create(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateStaffAccountRequest request) {
        StaffAccountCreatedResponse created = staffAccountService.create(request, jwt.getSubject());
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.created("Đã tạo tài khoản nhân viên", created));
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<StaffAccountResponse>>> list(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String departmentCode,
            @RequestParam(name = "q", required = false) String text,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        if (role != null && !ROLES.contains(role)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Vai trò lọc không hợp lệ");
        }
        if (status != null && !STATUSES.contains(status)) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER, "Trạng thái lọc phải là ACTIVE hoặc LOCKED");
        }
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new AppException(SystemErrorCode.INVALID_PARAMETER,
                    "Trang phải từ 0 và kích thước trang từ 1 đến " + MAX_PAGE_SIZE);
        }
        Page<StaffAccountResponse> result = staffAccountService.list(
                new StaffAccountService.Query(blankToNull(role), blankToNull(status), blankToNull(departmentCode),
                        blankToNull(text)),
                PageRequest.of(page, size));
        PaginationMeta meta = PaginationMeta.of(result.getNumber(), result.getSize(), result.getTotalElements(),
                result.getTotalPages(), result.hasNext(), result.hasPrevious());
        return ResponseEntity.ok(BaseResponse.okPaged(result.getContent(), meta));
    }

    @GetMapping("/{staffId}")
    public ResponseEntity<BaseResponse<StaffAccountResponse>> get(@PathVariable String staffId) {
        return ResponseEntity.ok(BaseResponse.ok(staffAccountService.get(staffId)));
    }

    @PatchMapping("/{staffId}")
    public ResponseEntity<BaseResponse<StaffAccountResponse>> update(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String staffId,
            @Valid @RequestBody UpdateStaffAccountRequest request) {
        return ResponseEntity.ok(BaseResponse.ok("Đã cập nhật thông tin nhân viên",
                staffAccountService.update(staffId, request, jwt.getSubject())));
    }

    @PostMapping("/{staffId}/lock")
    public ResponseEntity<BaseResponse<Void>> lock(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String staffId,
            @Valid @RequestBody AccountReasonRequest request) {
        staffAccountService.lock(staffId, request.reason(), jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã khoá tài khoản"));
    }

    @PostMapping("/{staffId}/unlock")
    public ResponseEntity<BaseResponse<Void>> unlock(@AuthenticationPrincipal Jwt jwt, @PathVariable String staffId) {
        staffAccountService.unlock(staffId, jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã mở khoá tài khoản"));
    }

    @PostMapping("/{staffId}/reset-password")
    public ResponseEntity<BaseResponse<TemporaryPasswordResponse>> resetPassword(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String staffId) {
        TemporaryPasswordResponse response = staffAccountService.resetPassword(staffId, jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã đặt lại mật khẩu", response));
    }

    @PostMapping("/{staffId}/reset-mfa")
    public ResponseEntity<BaseResponse<Void>> resetMfa(
            @AuthenticationPrincipal Jwt jwt, @PathVariable String staffId,
            @Valid @RequestBody AccountReasonRequest request) {
        staffAccountService.resetMfa(staffId, request.reason(), jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã đặt lại xác thực 2 bước. Người dùng sẽ đăng ký lại ở lần đăng nhập tiếp theo"));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
