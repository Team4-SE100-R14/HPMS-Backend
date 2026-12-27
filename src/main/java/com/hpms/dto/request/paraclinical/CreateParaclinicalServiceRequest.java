package com.hpms.dto.request.paraclinical;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Payload for creating a new paraclinical service in the hospital catalog (UC-DEPT-03). */
public record CreateParaclinicalServiceRequest(
        @NotBlank(message = "Mã dịch vụ không được để trống")
        @Size(min = 2, max = 50, message = "Mã dịch vụ phải từ 2 đến 50 ký tự")
        @Pattern(
                regexp = "^[A-Za-z0-9][A-Za-z0-9._-]{1,49}$",
                message = "Mã dịch vụ chỉ được chứa chữ cái, số và các ký tự '.', '_', '-'")
        String serviceCode,

        @NotBlank(message = "Tên dịch vụ không được để trống")
        @Size(min = 2, max = 255, message = "Tên dịch vụ phải từ 2 đến 255 ký tự")
        String serviceName,

        @NotBlank(message = "Loại dịch vụ không được để trống")
        String serviceType,

        @Size(max = 2000, message = "Mô tả dịch vụ tối đa 2000 ký tự")
        String description,

        Boolean requiresMediaAttachment) {
}
