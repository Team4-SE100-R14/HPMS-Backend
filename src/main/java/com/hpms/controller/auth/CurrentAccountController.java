package com.hpms.controller.auth;

import com.hpms.dto.response.auth.CurrentAccountResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.auth.CurrentAccountService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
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

    /** Name, role, departments and MFA state of the caller, which the token alone does not carry. */
    @GetMapping
    public ResponseEntity<BaseResponse<CurrentAccountResponse>> describe(@AuthenticationPrincipal Jwt jwt) {
        CurrentAccountResponse response = currentAccountService.describe(jwt.getSubject());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(BaseResponse.ok("Thông tin tài khoản đang đăng nhập", response));
    }
}
