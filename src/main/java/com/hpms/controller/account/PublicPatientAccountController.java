package com.hpms.controller.account;

import com.hpms.dto.request.account.RegisterPatientAccountRequest;
import com.hpms.dto.response.account.PatientAccountResponse;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.service.account.PatientAccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Patients opening their own login. Public by necessity ({@code /api/v1/public/**} needs no token), so the
 * service limits attempts and gives one answer for every kind of mismatch.
 */
@RestController
@RequestMapping("/api/v1/public/patient-accounts")
public class PublicPatientAccountController {

    private final PatientAccountService patientAccountService;

    public PublicPatientAccountController(PatientAccountService patientAccountService) {
        this.patientAccountService = patientAccountService;
    }

    @PostMapping
    public ResponseEntity<BaseResponse<PatientAccountResponse>> register(
            @Valid @RequestBody RegisterPatientAccountRequest request, HttpServletRequest http) {
        PatientAccountResponse account = patientAccountService.register(request, http.getRemoteAddr());
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
                .body(BaseResponse.created(
                        "Đã tạo tài khoản. Vui lòng đăng nhập bằng mã bệnh nhân và mật khẩu vừa đặt", account));
    }
}
