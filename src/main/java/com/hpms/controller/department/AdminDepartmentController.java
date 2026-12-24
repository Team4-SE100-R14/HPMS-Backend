package com.hpms.controller.department;

import com.hpms.dto.request.department.CreateDepartmentRequest;
import com.hpms.dto.request.department.UpdateDepartmentRequest;
import com.hpms.dto.response.common.BaseResponse;
import com.hpms.dto.response.department.DepartmentResponse;
import com.hpms.service.department.DepartmentService;
import com.hpms.util.TextUtil;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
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
 * Administrative management of hospital departments and bed-support configuration.
 * {@code SecurityConfig} restricts {@code /api/v1/admin/**} to the ADMIN role.
 */
@RestController
@RequestMapping("/api/v1/admin/departments")
public class AdminDepartmentController {

    private final DepartmentService departmentService;

    public AdminDepartmentController(DepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    @GetMapping
    public ResponseEntity<BaseResponse<List<DepartmentResponse>>> list(
            @RequestParam(defaultValue = "false") boolean activeOnly,
            @RequestParam(required = false) Boolean hasBeds,
            @RequestParam(required = false) String type,
            @RequestParam(name = "q", required = false) String query) {
        List<DepartmentResponse> departments = departmentService.listDepartments(
                new DepartmentService.Filter(activeOnly, hasBeds, TextUtil.blankToNull(type), TextUtil.blankToNull(query)));
        return ResponseEntity.ok(BaseResponse.ok("Danh sách khoa/phòng", departments));
    }

    @GetMapping("/{departmentCode}")
    public ResponseEntity<BaseResponse<DepartmentResponse>> get(@PathVariable String departmentCode) {
        return ResponseEntity.ok(BaseResponse.ok(departmentService.getDepartment(departmentCode)));
    }

    @PostMapping
    public ResponseEntity<BaseResponse<DepartmentResponse>> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateDepartmentRequest request) {
        DepartmentResponse created = departmentService.createDepartment(request, jwt.getSubject());
        return ResponseEntity.status(201).body(BaseResponse.created("Đã tạo khoa/phòng mới", created));
    }

    @PutMapping("/{departmentCode}")
    public ResponseEntity<BaseResponse<DepartmentResponse>> replace(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String departmentCode,
            @Valid @RequestBody UpdateDepartmentRequest request) {
        return ResponseEntity.ok(BaseResponse.ok("Đã cập nhật cấu hình khoa/phòng",
                departmentService.updateDepartment(departmentCode, request, jwt.getSubject())));
    }

    @PatchMapping("/{departmentCode}")
    public ResponseEntity<BaseResponse<DepartmentResponse>> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String departmentCode,
            @Valid @RequestBody UpdateDepartmentRequest request) {
        return ResponseEntity.ok(BaseResponse.ok("Đã cập nhật cấu hình khoa/phòng",
                departmentService.updateDepartment(departmentCode, request, jwt.getSubject())));
    }

    @DeleteMapping("/{departmentCode}")
    public ResponseEntity<BaseResponse<Void>> delete(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String departmentCode) {
        departmentService.deleteDepartment(departmentCode, jwt.getSubject());
        return ResponseEntity.ok(BaseResponse.ok("Đã xóa khoa/phòng", null));
    }
}
