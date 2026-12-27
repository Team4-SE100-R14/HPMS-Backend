package com.hpms.controller.paraclinical;

import com.hpms.controller.NoStoreResponses;
import com.hpms.dto.request.paraclinical.CreateParaclinicalServiceRequest;
import com.hpms.dto.request.paraclinical.UpdateParaclinicalServiceRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.paraclinical.AdminParaclinicalServiceResponse;
import com.hpms.service.paraclinical.ParaclinicalServiceAdminService;
import com.hpms.util.TextUtil;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Administrative management of the hospital paraclinical (CLS) service catalog (UC-DEPT-03).
 * {@code SecurityConfig} restricts {@code /api/v1/admin/**} to the ADMIN role.
 */
@RestController
@RequestMapping("/api/v1/admin/paraclinical-services")
public class AdminParaclinicalServiceController {

    private final ParaclinicalServiceAdminService adminService;

    public AdminParaclinicalServiceController(ParaclinicalServiceAdminService adminService) {
        this.adminService = adminService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<AdminParaclinicalServiceResponse>>> list(
            @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(required = false) String type,
            @RequestParam(name = "q", required = false) String query) {
        List<AdminParaclinicalServiceResponse> services = adminService.listServices(
                new ParaclinicalServiceAdminService.Filter(
                        activeOnly,
                        TextUtil.blankToNull(type),
                        TextUtil.blankToNull(query)));
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Danh mục dịch vụ cận lâm sàng", services));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<AdminParaclinicalServiceResponse>> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateParaclinicalServiceRequest request) {
        AdminParaclinicalServiceResponse created = adminService.createService(request, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.status(HttpStatus.CREATED))
                .body(BaseResponse.created("Đã thêm dịch vụ cận lâm sàng mới", created));
    }

    @PutMapping("/{serviceCode}")
    public ResponseEntity<BaseResponse<AdminParaclinicalServiceResponse>> replace(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String serviceCode,
            @Valid @RequestBody UpdateParaclinicalServiceRequest request) {
        AdminParaclinicalServiceResponse updated = adminService.updateService(serviceCode, request, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Đã cập nhật dịch vụ cận lâm sàng", updated));
    }

    @PatchMapping("/{serviceCode}")
    public ResponseEntity<BaseResponse<AdminParaclinicalServiceResponse>> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String serviceCode,
            @Valid @RequestBody UpdateParaclinicalServiceRequest request) {
        AdminParaclinicalServiceResponse updated = adminService.updateService(serviceCode, request, jwt.getSubject());
        return NoStoreResponses.of(ResponseEntity.ok())
                .body(BaseResponse.ok("Đã cập nhật dịch vụ cận lâm sàng", updated));
    }
}
