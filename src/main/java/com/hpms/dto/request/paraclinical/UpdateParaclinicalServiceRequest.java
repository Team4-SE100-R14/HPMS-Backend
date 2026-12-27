package com.hpms.dto.request.paraclinical;

import jakarta.validation.constraints.Size;

/**
 * Partial or full update payload for an existing paraclinical service catalog entry (UC-DEPT-03).
 * Null fields are left unchanged; an empty {@code description} clears the stored description.
 */
public record UpdateParaclinicalServiceRequest(
        @Size(min = 2, max = 255, message = "Tên dịch vụ phải từ 2 đến 255 ký tự")
        String serviceName,

        String serviceType,

        @Size(max = 2000, message = "Mô tả dịch vụ tối đa 2000 ký tự")
        String description,

        Boolean requiresMediaAttachment,

        Boolean isActive) {
}
