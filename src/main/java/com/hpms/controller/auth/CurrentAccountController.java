package com.hpms.controller.auth;

import com.hpms.dto.request.auth.UpdateOwnStaffProfileRequest;
import com.hpms.dto.request.patient.AvatarUploadInitRequest;
import com.hpms.dto.request.patient.ConfirmAvatarUploadRequest;
import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.auth.OwnAccountProfileResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.patient.AvatarUploadInitResponse;
import com.hpms.service.auth.CurrentAccountService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The signed-in account, for every role; needs a full access token (see {@code SecurityConfig}). */
@RestController
@RequestMapping("/api/v1/auth/me")
public class CurrentAccountController {

    private final CurrentAccountService currentAccountService;

    public CurrentAccountController(CurrentAccountService currentAccountService) {
        this.currentAccountService = currentAccountService;
    }

    /** Name, role, departments, MFA state and avatar of the caller, which the token alone does not carry. */
    @GetMapping
    public ResponseEntity<BaseResponse<CurrentAccountResponse>> describe(@AuthenticationPrincipal Jwt jwt) {
        CurrentAccountResponse response = currentAccountService.describe(jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(BaseResponse.ok("Thông tin tài khoản đang đăng nhập", response));
    }

    /** Full self-service profile details for the signed-in account. */
    @GetMapping("/profile")
    public ResponseEntity<BaseResponse<OwnAccountProfileResponse>> profile(@AuthenticationPrincipal Jwt jwt) {
        OwnAccountProfileResponse response = currentAccountService.profile(jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Thông tin hồ sơ cá nhân", response));
    }

    /** Self-service update of editable contact fields (phone number and address) for staff accounts. */
    @PatchMapping("/profile")
    public ResponseEntity<BaseResponse<OwnAccountProfileResponse>> updateProfile(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UpdateOwnStaffProfileRequest request) {
        OwnAccountProfileResponse updated = currentAccountService.updateProfile(jwt.getSubject(), request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã cập nhật thông tin cá nhân", updated));
    }

    /** Issues a short-lived signed S3 PUT URL for uploading a profile avatar image (<= 5 MB). */
    @PostMapping("/avatar/upload-url")
    public ResponseEntity<BaseResponse<AvatarUploadInitResponse>> initAvatarUpload(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody AvatarUploadInitRequest request) {
        AvatarUploadInitResponse init = currentAccountService.initAvatarUpload(jwt.getSubject(), request);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã tạo liên kết tải ảnh đại diện", init));
    }

    /** Confirms an uploaded avatar object in S3 and attaches it to the signed-in account. */
    @PostMapping("/avatar/confirm")
    public ResponseEntity<BaseResponse<OwnAccountProfileResponse>> confirmAvatarUpload(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ConfirmAvatarUploadRequest request) {
        OwnAccountProfileResponse updated = currentAccountService.confirmAvatarUpload(
                jwt.getSubject(), request.objectKey());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.PRAGMA, "no-cache")
                .body(BaseResponse.ok("Đã cập nhật ảnh đại diện", updated));
    }
}
