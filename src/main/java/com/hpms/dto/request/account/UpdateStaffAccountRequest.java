package com.hpms.dto.request.account;

import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * Partial update: a field left out (null) is not changed. {@code citizenId} may be an empty string to remove
 * the stored value. The role cannot be changed.
 */
public record UpdateStaffAccountRequest(
        @Pattern(regexp = "^[\\p{L}][\\p{L} .'’-]{1,99}$",
                message = "Họ tên gồm 2 đến 100 ký tự, chỉ chứa chữ cái, khoảng trắng, dấu chấm, gạch nối hoặc dấu nháy")
        String fullName,

        @Past(message = "Ngày sinh phải trước ngày hiện tại")
        LocalDate dateOfBirth,

        @Pattern(regexp = "MALE|FEMALE|OTHER", message = "Giới tính phải là MALE, FEMALE hoặc OTHER")
        String gender,

        @Pattern(regexp = "0\\d{9}", message = "Số điện thoại phải gồm 10 chữ số và bắt đầu bằng 0")
        String phoneNumber,

        @Pattern(regexp = "^(\\d{12})?$", message = "Số CCCD phải gồm đúng 12 chữ số")
        String citizenId,

        @Pattern(regexp = ".*\\S.*", message = "Địa chỉ không được để trống")
        @Size(max = 255, message = "Địa chỉ tối đa 255 ký tự")
        String address,

        @Size(min = 1, max = 10, message = "Phải có từ 1 đến 10 khoa/phòng")
        List<@Pattern(regexp = ".*\\S.*", message = "Mã khoa/phòng không được để trống") @Size(max = 50) String> departmentCodes
) {

    public boolean isEmpty() {
        return fullName == null && dateOfBirth == null && gender == null && phoneNumber == null
                && citizenId == null && address == null && departmentCodes == null;
    }
}
