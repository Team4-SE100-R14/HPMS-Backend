package com.hpms.controller.department;

import com.hpms.dto.request.department.CreateBedRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.department.AdminBedResponse;
import com.hpms.dto.response.department.BulkBedImportResponse;
import com.hpms.service.department.AdminBedService;
import com.hpms.util.TextUtil;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * Administrative bed inventory management. {@code SecurityConfig} restricts {@code /api/v1/admin/**} to ADMIN.
 */
@RestController
@RequestMapping("/api/v1/admin/beds")
public class AdminBedController {

    private static final String XLSX_MEDIA_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final AdminBedService adminBedService;

    public AdminBedController(AdminBedService adminBedService) {
        this.adminBedService = adminBedService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<AdminBedResponse>>> list(
            @RequestParam(required = false) String departmentCode) {
        return ResponseEntity.ok(BaseResponse.ok("Danh sách giường bệnh",
                adminBedService.listBeds(TextUtil.blankToNull(departmentCode))));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<AdminBedResponse>> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateBedRequest request) {
        AdminBedResponse created = adminBedService.createBed(request, jwt.getSubject());
        return ResponseEntity.status(201).body(BaseResponse.created("Đã thêm giường bệnh mới", created));
    }

    @GetMapping("/import-template")
    public ResponseEntity<byte[]> downloadImportTemplate() {
        byte[] content = adminBedService.generateImportTemplate();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(XLSX_MEDIA_TYPE))
                .contentLength(content.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("mau-nhap-giuong-benh.xlsx").build().toString())
                .cacheControl(CacheControl.noStore())
                .body(content);
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<BaseResponse<BulkBedImportResponse>> importBeds(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam("departmentCode") String departmentCode,
            @RequestParam("file") MultipartFile file) {
        BulkBedImportResponse result = adminBedService.importBeds(departmentCode, file, jwt.getSubject());
        String message = result.failedCount() == 0
                ? "Đã nhập thành công " + result.createdCount() + " giường bệnh"
                : "Đã nhập " + result.createdCount() + "/" + result.totalRows() + " giường bệnh";
        return ResponseEntity.ok(BaseResponse.ok(message, result));
    }
}
