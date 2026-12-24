package com.hpms.dto.request.department;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Payload for adding a new physical bed to a bed-enabled department.
 */
public record CreateBedRequest(
        @NotBlank(message = "Mã giường bệnh không được để trống")
        @Size(min = 2, max = 50, message = "Mã giường bệnh phải từ 2 đến 50 ký tự")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$",
                message = "Mã giường bệnh chỉ được chứa chữ cái, chữ số, dấu gạch dưới hoặc dấu gạch ngang")
        String bedId,

        @NotBlank(message = "Số phòng không được để trống")
        @Size(max = 50, message = "Số phòng không được vượt quá 50 ký tự")
        String roomNumber,

        @NotBlank(message = "Mã khoa/phòng không được để trống")
        @Size(max = 50, message = "Mã khoa/phòng không được vượt quá 50 ký tự")
        String departmentCode
) {
}
