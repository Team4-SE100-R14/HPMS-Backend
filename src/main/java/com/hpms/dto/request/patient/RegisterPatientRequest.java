package com.hpms.dto.request.patient;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Demographic details entered at the front desk for a patient who is not in the system yet (UC-ADM-02).
 * The patient code ({@code BN-YY-xxxx}) and the lifetime health record are created by the system.
 */
public record RegisterPatientRequest(
        @NotBlank(message = "Họ tên không được để trống")
        @Pattern(regexp = "^[\\p{L}][\\p{L} .'’-]{1,99}$",
                message = "Họ tên gồm 2 đến 100 ký tự, chỉ chứa chữ cái, khoảng trắng, dấu chấm, gạch nối hoặc dấu nháy")
        String fullName,

        @NotNull(message = "Ngày sinh không được để trống")
        @Past(message = "Ngày sinh phải trước ngày hiện tại")
        LocalDate dateOfBirth,

        @NotNull(message = "Giới tính không được để trống")
        @Pattern(regexp = "MALE|FEMALE|OTHER", message = "Giới tính phải là MALE, FEMALE hoặc OTHER")
        String gender,

        @NotBlank(message = "Số điện thoại không được để trống")
        @Pattern(regexp = "0\\d{9}", message = "Số điện thoại phải gồm 10 chữ số và bắt đầu bằng 0")
        String phoneNumber,

        @NotBlank(message = "Tên người liên hệ khẩn cấp không được để trống")
        @Size(max = 100, message = "Tên người liên hệ khẩn cấp tối đa 100 ký tự")
        String emergencyContactName,

        @NotBlank(message = "Số điện thoại người liên hệ khẩn cấp không được để trống")
        @Pattern(regexp = "0\\d{9}",
                message = "Số điện thoại người liên hệ khẩn cấp phải gồm 10 chữ số và bắt đầu bằng 0")
        String emergencyContactPhone,

        @NotBlank(message = "Số CCCD không được để trống")
        @Pattern(regexp = "^\\d{12}$", message = "Số CCCD phải bao gồm đúng 12 chữ số")
        String citizenId,

        @Pattern(regexp = "^([A-Za-z0-9]{10,20})?$", message = "Số thẻ BHYT gồm 10 đến 20 chữ cái hoặc chữ số")
        String healthInsuranceNumber,

        @Size(max = 255, message = "Địa chỉ tối đa 255 ký tự")
        String address
) {
}
